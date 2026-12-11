package com.dueflow.coupon;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CouponMapper extends BaseMapper<Coupon> {
    /**
     * 条件锁券，防超用
     */
    @Update("UPDATE coupons SET status='LOCKED', order_id=#{orderId} " +
            "WHERE id=#{id} AND user_id=#{userId} AND status='UNUSED' AND expire_at > NOW()")
    int lockIfUnused(@Param("id") Long id, @Param("userId") Long userId, @Param("orderId") Long orderId);

    @Update("UPDATE coupons SET status='USED' WHERE id=#{id} AND order_id=#{orderId} AND status='LOCKED'")
    int useIfLocked(@Param("id") Long id, @Param("orderId") Long orderId);

    @Update("UPDATE coupons SET status='UNUSED', order_id=NULL " +
            "WHERE id=#{id} AND order_id=#{orderId} AND status='LOCKED' AND expire_at > NOW()")
    int releaseIfLocked(@Param("id") Long id, @Param("orderId") Long orderId);

    @Update("UPDATE coupons SET status='EXPIRED' " +
            "WHERE id=#{id} AND order_id=#{orderId} AND status='LOCKED' AND expire_at <= NOW()")
    int expireIfLockedAndExpired(@Param("id") Long id, @Param("orderId") Long orderId);

    @Update("UPDATE coupons SET status='EXPIRED' WHERE id=#{id} AND status='UNUSED'")
    int expireIfUnused(@Param("id") Long id);
}
