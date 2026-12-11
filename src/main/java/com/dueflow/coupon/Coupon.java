package com.dueflow.coupon;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("coupons")
public class Coupon {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String status;
    // 【修改为】W5-B：券开始参与计价，下单时从商品总额中抵扣
    private BigDecimal discount;
    private LocalDateTime expireAt;
    private Long orderId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public enum Status {
        UNUSED, LOCKED, USED, EXPIRED
    }
}
