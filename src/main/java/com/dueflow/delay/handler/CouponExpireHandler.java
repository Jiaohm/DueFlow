package com.dueflow.delay.handler;

import com.dueflow.coupon.CouponMapper;
import com.dueflow.delay.DelayTask;
import com.dueflow.delay.TaskHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
@RequiredArgsConstructor
public class CouponExpireHandler implements TaskHandler {

    private final CouponMapper couponMapper;

    @Override
    public DelayTask.Type type() {
        return DelayTask.Type.COUPON_EXPIRE;
    }

    @Override
    @Transactional
    public void handle(DelayTask task) {
        Long couponId = Long.valueOf(task.getBizKey());
        int expired = couponMapper.expireIfUnused(couponId);
        if (expired == 1) {
            log.info("coupon {} expired", couponId);
        } else {
            // 券已被订单锁定(LOCKED) 或已使用
            log.info("coupon {} not in UNUSED state, skip expire", couponId);
        }
    }
}
