package com.dueflow.delay.handler;

import com.dueflow.coupon.CouponMapper;
import com.dueflow.delay.DelayTask;
import com.dueflow.delay.TaskHandler;
import com.dueflow.order.Order;
import com.dueflow.order.OrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderPayTimeoutHandler implements TaskHandler {

    private final OrderMapper orderMapper;
    private final CouponMapper couponMapper;

    @Override
    public DelayTask.Type type() {
        return DelayTask.Type.ORDER_PAY_TIMEOUT;
    }

    /**
     * 延迟任务不是命令，是检查条件的机会：
     * 只有订单仍是 UNPAID 时才取消，已支付则直接 no-op。
     */
    @Override
    @Transactional
    public void handle(DelayTask task) {
        Long orderId = Long.valueOf(task.getBizKey());
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            log.warn("order {} not found, skip pay timeout", orderId);
            return;
        }

        // 【修改为】W5-B：原 cancelIfUnpaid 只处理 UNPAID，发起支付后回调没到会把订单卡在 PAYING。
        // 现在 UNPAID / PAYING 都取消；晚到的支付回调由 payNotify 自动退款。
        int canceled = orderMapper.cancelIfUnpaidOrPaying(orderId, order.getUserId());
        if (canceled == 0) {
            log.info("order {} already paid or canceled, skip pay timeout", orderId);
            return;
        }

        if (order.getCouponId() != null) {
            int released = couponMapper.releaseIfLocked(order.getCouponId(), orderId);   // 券退回成功
            if (released == 0) {           // 券已经过期
                couponMapper.expireIfLockedAndExpired(order.getCouponId(), orderId);
            }
        }
        log.info("order {} canceled by pay timeout", orderId);
    }
}
