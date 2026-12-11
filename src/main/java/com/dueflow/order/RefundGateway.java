package com.dueflow.order;

import com.dueflow.config.DemoProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;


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
