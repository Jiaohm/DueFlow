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
     * 退款失败抛异常，DelayTaskExecutor 会重试；超过 maxRetry 进 DEAD，管理页可 replay。
     */
    @Override
    @Transactional
    public void handle(DelayTask task) {
        Long orderId = Long.valueOf(task.getBizKey());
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
            Order current = orderMapper.selectByIdForUpdate(orderId);
            if (current != null && Order.Status.REFUNDED.name().equals(current.getStatus())) {
                return;
            }
            throw new IllegalStateException("order " + orderId + " refund state changed");
        }
        log.info("[MOCK REFUND] order {} refunded because merchant did not accept", orderId);
    }
}
