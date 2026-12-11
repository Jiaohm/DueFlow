package com.dueflow.order;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("orders")
public class Order {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long shopId;
    private Long couponId;
    private String clientRequestId;
    private BigDecimal amount;
    private String status;
    private String payNo;     // 支付单号
    private LocalDateTime payTime;
    private LocalDateTime acceptTime;
    private LocalDateTime cancelTime;
    private LocalDateTime refundTime;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public enum Status {
        // REFUNDING 先做 CAS，防止并发接单后又退款；外部退款失败时事务回滚，由任务重试。
        UNPAID, PAYING, PAID, ACCEPTED, COMPLETED, CANCELED, REFUNDING, REFUNDED
    }
}
