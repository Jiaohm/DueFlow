package com.dueflow.delay;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("delay_tasks")
public class DelayTask {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String bizType;
    private String bizKey;
    private LocalDateTime executeAt;
    private String status;
    private Integer retryCount;
    private Integer maxRetry;
    private LocalDateTime claimTime;
    private String payload;
    private String traceId;
    private String lastError;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public enum Type {
        ORDER_PAY_TIMEOUT, MERCHANT_ACCEPT_TIMEOUT, COUPON_EXPIRE, APPOINTMENT_REMIND
    }

    public enum Status {
        PENDING, CLAIMED, SUCCESS, DEAD
    }
}
