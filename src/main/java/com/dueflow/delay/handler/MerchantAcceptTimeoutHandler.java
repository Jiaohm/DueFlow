package com.dueflow.delay.handler;

import com.dueflow.delay.DelayTask;
import com.dueflow.delay.TaskHandler;
import com.dueflow.order.Order;
import com.dueflow.order.OrderMapper;
import com.dueflow.order.RefundGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
@RequiredArgsConstructor
public class MerchantAcceptTimeoutHandler implements TaskHandler {

    private final OrderMapper orderMapper;
    private final RefundGateway refundGateway;

    @Override
    public DelayTask.Type type() {
        return DelayTask.Type.MERCHANT_ACCEPT_TIMEOUT;
    }

    /**
     * 【修改为】Tier A：原实现直接 refundIfPaid（PAID → REFUNDED），退款失败没有重试入口，
     * 也无法阻止退款和商家接单并发时两边都成功。
     * 现在：CAS PAID → REFUNDING（接单 CAS 只认 PAID）→ 调 mock 退款 → REFUNDING → REFUNDED。
     * 退款失败抛异常，DelayTaskExecutor 会重试；超过 maxRetry 进 DEAD，管理页可 replay。
     */
    @Override
    @Transactional
    public void handle(DelayTask task) {
        Long orderId = Long.valueOf(task.getBizKey());
        // 【修改为】Tier A：入口用当前读锁订单行，和商家接单 CAS 串行；
        // 原实现用普通 SELECT，退款/接单并发时可能拿旧快照做判断。
        Order order = orderMapper.selectByIdForUpdate(orderId);
        if (order == null) {
            log.warn("order {} not found, skip accept timeout", orderId);
            return;
        }
        if (orderMapper.markRefundingIfPaid(orderId) == 0) {
            log.info("order {} already accepted/refunding/refunded, skip accept timeout", orderId);
            return;
        }
        refundGateway.refund(order);
        if (orderMapper.markRefunded(orderId) == 0) {
            // 【修改为】Tier A：CAS 失败后的回查也用当前读，避免旧快照仍看到 PAID。
            Order current = orderMapper.selectByIdForUpdate(orderId);
            if (current != null && Order.Status.REFUNDED.name().equals(current.getStatus())) {
                return;
            }
            throw new IllegalStateException("order " + orderId + " refund state changed");
        }
        log.info("[MOCK REFUND] order {} refunded because merchant did not accept", orderId);
    }
}
