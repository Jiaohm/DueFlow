package com.dueflow.coupon;

import com.dueflow.common.BizException;
import com.dueflow.config.DemoProperties;
import com.dueflow.delay.DelayTask;
import com.dueflow.delay.DelayTaskService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class CouponService {

    private final CouponMapper couponMapper;
    private final DelayTaskService delayTaskService;
    private final DemoProperties properties;

    /**
     * 发券 + 埋过期任务
     */
    @Transactional
    public Coupon issue(Long userId, Long expireInSeconds, BigDecimal discount) {
        long seconds = expireInSeconds != null ? expireInSeconds : properties.couponExpire().toSeconds();
        Coupon coupon = new Coupon();
        // 券在发放时就指定了属于哪个用户
        coupon.setUserId(userId);
        coupon.setStatus(Coupon.Status.UNUSED.name());
        // 【修改为】W5-B：券带抵扣金额，下单时参与服务端计价
        coupon.setDiscount(discount != null ? discount : new BigDecimal("10.00"));
        coupon.setExpireAt(LocalDateTime.now().plusSeconds(seconds));
        couponMapper.insert(coupon);       // 插入一条券数据
        // 插入一条【券过期】延迟任务
        delayTaskService.create(
                DelayTask.Type.COUPON_EXPIRE,
                coupon.getId().toString(),
                coupon.getExpireAt(),
                Map.of("couponId", coupon.getId())   // {couponId:3}
        );
        log.info("coupon {} issued, expire at {}", coupon.getId(), coupon.getExpireAt());
        return coupon;  // 返回 Coupon JSON（此时事务提交，两条记录同时落库）
    }

    /**
     * 【修改为】W5-B：查询校验归属，避免看到别人的券。
     */
    public Coupon get(Long userId, Long id) {
        Coupon coupon = couponMapper.selectById(id);
        if (coupon == null || !coupon.getUserId().equals(userId)) {
            throw new BizException("优惠券不存在");
        }
        return coupon;
    }
}
