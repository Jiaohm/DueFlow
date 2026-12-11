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
    // 【修改为】Tier A：下单幂等键；原方案没有该字段，客户端重试会创建多张订单。
    private String clientRequestId;
    private BigDecimal amount;
    private String status;
    // 【修改为】W5-B：发起支付时生成，回调按 payNo 校验，避免旧回调覆盖新支付
    private String payNo;     // 支付单号
    private LocalDateTime payTime;
    private LocalDateTime acceptTime;
    private LocalDateTime cancelTime;
    private LocalDateTime refundTime;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public enum Status {
        // 【修改为】W5-B：UNPAID → PAYING → PAID，支付中单独一个状态
        // 【修改为】Tier A：退款不再直接 PAID/CANCELED → REFUNDED。
        // REFUNDING 先做 CAS，防止并发接单后又退款；外部退款失败时事务回滚，由任务重试。
        UNPAID, PAYING, PAID, ACCEPTED, COMPLETED, CANCELED, REFUNDING, REFUNDED
    }
}
