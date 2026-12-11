package com.dueflow.order;

import com.dueflow.common.BizException;
import com.dueflow.config.DemoProperties;
import com.dueflow.coupon.Coupon;
import com.dueflow.coupon.CouponMapper;
import com.dueflow.delay.DelayTask;
import com.dueflow.delay.DelayTaskService;
import com.dueflow.product.Product;
import com.dueflow.product.ProductMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 【修改为】W5-B：原实现里 userId 和 amount 都由请求传入，支付也是直接改 PAID；
 * 现在 userId 来自登录态、金额由服务端计价、PAID 只能由支付回调推进。
 * 订单状态机：UNPAID → PAYING → PAID → ACCEPTED → COMPLETED，逆向为 CANCELED / REFUNDED。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final ProductMapper productMapper;
    private final CouponMapper couponMapper;
    private final DelayTaskService delayTaskService;
    private final DemoProperties properties;
    private final RefundGateway refundGateway;

    /**
     * 建单 + 明细 + 锁券 + 支付超时任务，同一事务。
     * 【修改为】Tier A：原方案没有幂等键，同一请求重试会创建多张订单、重复锁券。
     * 现在先按 (userId, Idempotency-Key) 查已有订单；并发撞唯一索引时回查并返回原单。
     */
    @Transactional
    public Order create(Long userId, String idempotencyKey, CreateOrderRequest request) {
        // 即本次请求编号
        String requestId = (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey;
        if (requestId != null) {
            Order existing = orderMapper.selectByClientRequestId(userId, requestId);
            if (existing != null) {
                log.info("duplicate create request {}, return order {}", requestId, existing.getId());
                return existing;   // 幂等，防止双击产生重复订单
            }
        }

        List<Long> productIds = request.items().stream().map(CreateOrderRequest.Item::productId).toList(); // 1
        // 一条 SQL 批量查 + 把 List<Product> 转成 Map<id, Product>
        Map<Long, Product> products = productMapper.selectBatchIds(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity(), (a, b) -> a));

        // 服务端计价：商品必须存在、在售、属于本店
        BigDecimal goodsAmount = BigDecimal.ZERO;
        for (CreateOrderRequest.Item item : request.items()) {
            Product product = products.get(item.productId());
            if (product == null  // 不存在/已下架/不是这家店的商品
                    || !Product.Status.ON_SALE.name().equals(product.getStatus())
                    || !product.getShopId().equals(request.shopId())) {
                throw new BizException("商品不存在或不可售: " + item.productId());
            }
            goodsAmount = goodsAmount.add(product.getPrice().multiply(BigDecimal.valueOf(item.quantity())));
        }

        // 券抵扣：只允许本人的、未使用的、未过期的券
        BigDecimal discount = BigDecimal.ZERO;
        if (request.couponId() != null) {
            Coupon coupon = couponMapper.selectById(request.couponId());
            if (coupon == null
                    || !coupon.getUserId().equals(userId)   // 必须是本人的券
                    || !Coupon.Status.UNUSED.name().equals(coupon.getStatus())
                    || !coupon.getExpireAt().isAfter(LocalDateTime.now())) {
                throw new BizException("优惠券不可用");
            }
            discount = coupon.getDiscount() == null ? BigDecimal.ZERO : coupon.getDiscount();
        }
        BigDecimal amount = goodsAmount.subtract(discount).max(new BigDecimal("0.01"));

        Order order = new Order();
        order.setUserId(userId);
        order.setShopId(request.shopId());
        order.setCouponId(request.couponId());
        order.setClientRequestId(requestId);
        order.setAmount(amount);
        order.setStatus(Order.Status.UNPAID.name());
        try {
            orderMapper.insert(order);
        } catch (DuplicateKeyException e) {
            // 【修改为】Tier A：并发重复请求由唯一索引兜底；回查后返回已有订单，
            // 不再插入订单明细、重复锁券、重复创建超时任务。
            // 必须用 FOR UPDATE 当前读：普通 SELECT 在 REPEATABLE READ 下仍是旧快照，看不到对方刚提交的订单。
            Order existing = requestId == null ? null
                    : orderMapper.selectByClientRequestIdForUpdate(userId, requestId);
            // 数据库唯一索引 uk_orders_request(user_id, client_request_id)
            if (existing != null) {
                log.info("concurrent duplicate create request {}, return order {}", requestId, existing.getId());
                return existing;
            }
            throw e;
        }

        for (CreateOrderRequest.Item item : request.items()) {
            Product product = products.get(item.productId());
            OrderItem row = new OrderItem();
            row.setOrderId(order.getId());
            row.setProductId(product.getId());
            row.setProductName(product.getName());
            row.setPrice(product.getPrice());     // 存的都是快照
            row.setQuantity(item.quantity());
            orderItemMapper.insert(row);   //插入order_items 表，一个order对应多个order_items项
        }

        if (request.couponId() != null) {
            int locked = couponMapper.lockIfUnused(request.couponId(), userId, order.getId());
            if (locked == 0) {
                throw new BizException("优惠券不可用");
            }
        }

        LocalDateTime payTimeoutAt = LocalDateTime.now().plus(properties.payTimeout());
        delayTaskService.create(    // 创建支付超时任务
                DelayTask.Type.ORDER_PAY_TIMEOUT,
                order.getId().toString(),
                payTimeoutAt,
                Map.of("orderId", order.getId())
        );
        log.info("order {} created by user {}, goods {} - discount {} = {}",
                order.getId(), userId, goodsAmount, discount, amount);
        return orderMapper.selectById(order.getId());   // 回读，拿到数据库生成的 createdAt
    }

    /**
     * 发起支付：UNPAID → PAYING，返回支付单号。重复调用返回同一个 payNo。
     */
    @Transactional
    public Map<String, Object> pay(Long userId, Long id) {
        Order order = requireOrder(id, userId);

        if (Order.Status.PAID.name().equals(order.getStatus())
                || Order.Status.ACCEPTED.name().equals(order.getStatus())
                || Order.Status.COMPLETED.name().equals(order.getStatus())) {
            return Map.of("orderId", id, "status", order.getStatus(),
                    "payNo", order.getPayNo() == null ? "" : order.getPayNo());
        }
        // 已经生成了payNo，拉取了支付，但是钱还没到
        if (Order.Status.PAYING.name().equals(order.getStatus())) {
            return Map.of("orderId", id, "status", order.getStatus(), "payNo", order.getPayNo());
        }
        if (!Order.Status.UNPAID.name().equals(order.getStatus())) {
            throw new BizException("订单当前状态不可支付");
        }
        // 生成 payNo
        String payNo = UUID.randomUUID().toString().replace("-", "");
        if (orderMapper.markPaying(id, userId, payNo) == 0) {
            throw new BizException("订单状态已变化，请刷新");
        }
        // 此时订单还是没付款。 前端拿 payNo 去调支付平台
        log.info("order {} pay initiated, payNo {}", id, payNo);
        return Map.of("orderId", id, "status", Order.Status.PAYING.name(), "payNo", payNo);
    }

    /**
     * 支付回调：验签 + 校验金额 + CAS PAYING → PAID。
     * 【修改为】Tier A：原方案签名只覆盖 orderId/payNo，金额可被篡改；
     * 且 REFUNDED 等终态收到回调会抛异常，支付平台会无限重试。
     */
    @Transactional
    public void payNotify(Long orderId, String payNo, BigDecimal amount, String sign, boolean success) {
        if (amount == null || !PaySign.verify(orderId, payNo, amount, sign)) {
            throw new BizException("支付回调验签失败");
        }
        // 【修改为】Tier A：原实现这里用普通 SELECT（快照读）。如果支付超时先提交 CANCELED，
        // payIfPaying 会更新 0 行；后面的第二次 SELECT 仍复用旧快照看到 PAYING，
        // 于是误走 case PAYING 返回 200，订单已取消但钱没退。
        // 现在入口直接 FOR UPDATE 当前读并锁住订单行，回调和超时/用户取消只能按行锁串行。
        Order order = orderMapper.selectByIdForUpdate(orderId);
        if (order == null) {
            throw new BizException("订单不存在");
        }
        // 【修改为】Tier A：原方案不校验回调金额，签名通过就能把订单改成 PAID。
        if (order.getAmount().compareTo(amount) != 0) {
            throw new BizException("支付金额不匹配");
        }
        if (!success) {
            log.info("order {} pay failed, keep PAYING until timeout", orderId);
            return;  // 等超时任务
        }
        // 此时才支付完成
        if (orderMapper.payIfPaying(orderId, payNo) > 0) {
            if (order.getCouponId() != null) {
                int used = couponMapper.useIfLocked(order.getCouponId(), orderId);
                if (used == 0) {
                    // 【修改为】Tier A：原实现抛异常会让整个回调事务回滚，订单卡在 PAYING，
                    // 支付平台会一直重试。钱已到账时不能因为券状态异常而否定支付；先记录，交对账发现。
                    log.warn("order {} paid but coupon {} not LOCKED, leave for reconcile",
                            orderId, order.getCouponId());
                }
            }
            LocalDateTime acceptTimeoutAt = LocalDateTime.now().plus(properties.acceptTimeout());
            delayTaskService.create(
                    DelayTask.Type.MERCHANT_ACCEPT_TIMEOUT,
                    orderId.toString(),
                    acceptTimeoutAt,
                    Map.of("orderId", orderId)
            );
            log.info("order {} paid by notify", orderId);
            return;
        }
        // 【修改为】Tier A：CAS 失败后不再做第二次普通 SELECT；order 是入口锁住的那一行，状态稳定。
        switch (Order.Status.valueOf(order.getStatus())) {
            // 【修改为】Tier A：终态收到重复回调应幂等成功，不能抛异常让支付平台无限重试。
            case PAID, ACCEPTED, COMPLETED, REFUNDING, REFUNDED ->
                    log.info("order {} duplicate/terminal notify, ignore", orderId);
            case PAYING -> {
                if (!payNo.equals(order.getPayNo())) {
                    throw new BizException("支付单号不匹配");
                }
                log.info("order {} notify already processing", orderId);
            }
            case CANCELED -> {
                // 【修改为】Tier A：原实现直接 CANCELED → REFUNDED，退款失败无重试入口。
                // 现在先 CAS 到 REFUNDING，调 mock 退款，成功再 REFUNDED；失败抛异常让支付平台重试回调。
                // 【修改为】Tier A：晚到回调也要匹配订单当前 payNo，避免旧支付单触发退款。
                if (!payNo.equals(order.getPayNo())) {
                    throw new BizException("支付单号不匹配");
                }
                if (orderMapper.markRefundingIfCanceled(orderId) > 0) {
                    refundGateway.refund(order);
                    if (orderMapper.markRefunded(orderId) == 0) {
                        throw new IllegalStateException("order " + orderId + " refund state changed");
                    }
                }
                log.warn("order {} canceled but paid late, auto refunded", orderId);
            }
            default -> throw new BizException("订单状态不允许支付回调: " + order.getStatus());
        }
    }

    /**
     * 商家接单。
     * 【修改为】Tier A：原实现 accept(Long id) 只按 orderId 做 CAS，不校验操作人/店铺，
     * 任意登录用户传一个 orderId 就能接单。现在先校验订单属于当前商家店铺，再改状态。
     */
    @Transactional
    public Order accept(Long shopId, Long id) {
        Order order = orderMapper.selectById(id);
        if (order == null) {
            throw new BizException("订单不存在");
        }
        if (!order.getShopId().equals(shopId)) {
            throw new BizException("无权操作该店铺订单");
        }
        int accepted = orderMapper.acceptIfPaid(id);
        if (accepted == 0) {
            // 【修改为】Tier A：CAS 失败后用当前读回查；普通 SELECT 可能仍是旧快照，
            // 并发接单时会把已 ACCEPTED 误判成 PAID，重复请求返回 400。
            Order current = orderMapper.selectByIdForUpdate(id);
            if (current != null && Order.Status.ACCEPTED.name().equals(current.getStatus())) {
                return current;
            }
            throw new BizException("订单当前状态不可接单");
        }
        log.info("order {} accepted by merchant shop {}", id, shopId);
        return orderMapper.selectById(id);
    }

    @Transactional
    public Order complete(Long userId, Long id) {
        int done = orderMapper.completeIfAccepted(id, userId);
        if (done == 0) {
            // 【修改为】Tier A：CAS 失败后用当前读回查，避免并发完成后旧快照仍显示 ACCEPTED。
            Order current = requireOrderForUpdate(id, userId);
            if (Order.Status.COMPLETED.name().equals(current.getStatus())) {
                return current;
            }
            throw new BizException("订单当前状态不可完成");
        }
        log.info("order {} completed", id);
        return orderMapper.selectById(id);
    }

    @Transactional
    public Order cancel(Long userId, Long id) {
        Order order = requireOrder(id, userId);
        int canceled = orderMapper.cancelIfUnpaidOrPaying(id, userId);
        if (canceled == 0) {
            // 【修改为】Tier A：CAS 失败后用当前读回查，避免并发取消时旧快照仍显示 PAYING。
            Order current = requireOrderForUpdate(id, userId);
            if (Order.Status.CANCELED.name().equals(current.getStatus())) {
                return current;
            }
            throw new BizException("订单当前状态不可取消");
        }
        releaseCoupon(order);
        log.info("order {} canceled by user {}", id, userId);
        return orderMapper.selectById(id);
    }

    public Order get(Long userId, Long id) {
        return requireOrder(id, userId);
    }

    /** 【修改为】Tier A：mock 支付回调从订单取真实金额来签名，避免调用方自带金额。 */
    public Order getForPay(Long id) {
        return orderMapper.selectById(id);
    }

    private void releaseCoupon(Order order) {
        if (order.getCouponId() == null) {
            return;
        }
        int released = couponMapper.releaseIfLocked(order.getCouponId(), order.getId());
        if (released == 0) {
            couponMapper.expireIfLockedAndExpired(order.getCouponId(), order.getId());
        }
    }

    private Order requireOrder(Long id, Long userId) {
        Order order = orderMapper.selectById(id);
        if (order == null || !order.getUserId().equals(userId)) {  // 必须是本人订单
            throw new BizException("订单不存在");
        }
        return order;
    }

    /** 【修改为】Tier A：CAS 失败后的归属回查用当前读，避免 REPEATABLE READ 旧快照误判状态。 */
    private Order requireOrderForUpdate(Long id, Long userId) {
        Order order = orderMapper.selectByIdForUpdate(id);
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BizException("订单不存在");
        }
        return order;
    }
}
