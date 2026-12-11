package com.dueflow.order;

import com.dueflow.config.DemoProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * mock 退款渠道。
 * 【修改为】Tier A：原方案没有“外部退款”这一步，直接把订单状态改成 REFUNDED，
 * 因此退款失败没有重试入口。现在把退款动作抽出来，失败抛异常交给已有任务重试；
 * 真实系统应在这里用 orderId 作为幂等键调用退款网关。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundGateway {

    private final DemoProperties properties;
    private final AtomicInteger calls = new AtomicInteger();

    public void refund(Order order) {
        int attempt = calls.getAndIncrement();
        if (attempt < properties.refundFailTimes()) {
            // 演示开关：前 N 次失败，观察 DelayTaskExecutor 的退避重试/DEAD/replay。
            throw new IllegalStateException("mock refund failed, attempt " + (attempt + 1));
        }
        log.info("[MOCK REFUND] order {} amount {} refunded", order.getId(), order.getAmount());
    }
}
