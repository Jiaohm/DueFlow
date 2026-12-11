package com.dueflow.order;

import com.dueflow.auth.UserContext;
import com.dueflow.common.BizException;
import com.dueflow.config.DemoProperties;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 【修改为】W5-B：userId 不再从请求体取，统一来自登录态；
 * pay 改为“发起支付”，真正支付成功由 /api/pay/notify 回调推进。
 * 【修改为】Tier A：create 增加 Idempotency-Key；accept 增加商家身份/店铺归属校验。
 */
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final DemoProperties properties;

    // request: {"shopId":1,"items":[{"productId":1,"quantity":2}],"couponId":1}
    // 这里会先进入拦截器
    @PostMapping
    public Order create(@RequestBody @Valid CreateOrderRequest request,
                        @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        // 【修改为】Tier A：原方案没有幂等键，客户端双击/超时重试会创建多张订单并重复锁券。
        // 现在把 key 透传到 service，由 (user_id, client_request_id) 唯一索引兜底。
        return orderService.create(UserContext.get(), idempotencyKey, request);
    }

    @PostMapping("/{id}/pay")
    public Map<String, Object> pay(@PathVariable Long id) {
        return orderService.pay(UserContext.get(), id);
    }

    @PostMapping("/{id}/accept")
    public Order accept(@PathVariable Long id) {
        // 【修改为】Tier A：原方案 accept 只传 orderId，不校验操作人，
        // 任意登录用户都能接任意店铺的订单（越权）。
        // 现在先校验登录 userId 是配置的商家，再由 service 校验订单属于该商家店铺。
        if (!properties.merchant().userId().equals(UserContext.get())) {
            throw new BizException("仅商家可接单");
        }
        return orderService.accept(properties.merchant().shopId(), id);
    }

    @PostMapping("/{id}/complete")
    public Order complete(@PathVariable Long id) {
        return orderService.complete(UserContext.get(), id);
    }

    @PostMapping("/{id}/cancel")
    public Order cancel(@PathVariable Long id) {
        return orderService.cancel(UserContext.get(), id);
    }

    @GetMapping("/{id}")
    public Order get(@PathVariable Long id) {
        return orderService.get(UserContext.get(), id);
    }
}
