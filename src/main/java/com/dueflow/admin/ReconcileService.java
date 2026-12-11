package com.dueflow.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 【修改为】W3 新增：最小只读对账。
 * 只报告差异，不自动修；修复走 /api/admin/tasks/{id}/replay。
 * 定时化只需加 @Scheduled；当前先手动触发，降低复杂度。
 */
@Service
@RequiredArgsConstructor
public class ReconcileService {

    private final JdbcTemplate jdbc;

    public Map<String, Object> reconcile() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("checkedAt", LocalDateTime.now());

        // 1. 订单 UNPAID 超过 1 分钟，但任务不存在或不是 SUCCESS/DEAD
        result.put("overdueUnpaid", jdbc.queryForList("""
                SELECT o.id AS order_id, o.status, o.created_at,
                       t.id AS task_id, t.status AS task_status, t.execute_at
                FROM orders o
                LEFT JOIN delay_tasks t
                  ON t.biz_type = 'ORDER_PAY_TIMEOUT' AND t.biz_key = CAST(o.id AS CHAR)
                WHERE o.status = 'UNPAID'
                  AND o.created_at < NOW() - INTERVAL 1 MINUTE
                  -- 【修改为】W4：DEAD 不是“业务已完成”，必须报出来；原来的 NOT IN(...,'DEAD') 会漏
                  AND (t.id IS NULL OR t.status <> 'SUCCESS')
                LIMIT 100
                """));

        // 2. 任务 SUCCESS 但订单仍是 UNPAID（该取消没取消）
        result.put("successButUnpaid", jdbc.queryForList("""
                SELECT t.id AS task_id, t.biz_key AS order_id,
                       t.status AS task_status, o.status AS order_status
                FROM delay_tasks t
                JOIN orders o ON o.id = CAST(t.biz_key AS UNSIGNED)
                WHERE t.biz_type = 'ORDER_PAY_TIMEOUT'
                  AND t.status = 'SUCCESS'
                  AND o.status = 'UNPAID'
                LIMIT 100
                """));

        // 3. 券 LOCKED 但订单已 CANCELED/REFUNDED（该释放没释放）
        result.put("lockedCouponOnClosedOrder", jdbc.queryForList("""
                SELECT c.id AS coupon_id, c.status AS coupon_status,
                       o.id AS order_id, o.status AS order_status
                FROM coupons c
                JOIN orders o ON o.id = c.order_id
                WHERE c.status = 'LOCKED'
                  AND o.status IN ('CANCELED', 'REFUNDED')
                LIMIT 100
                """));

        // 4. 预约已过时间但仍是 BOOKED，且提醒任务不存在或不是 SUCCESS/DEAD
        result.put("missedAppointmentReminder", jdbc.queryForList("""
                SELECT a.id AS appointment_id, a.status, a.appoint_time,
                       t.id AS task_id, t.status AS task_status
                FROM appointments a
                LEFT JOIN delay_tasks t
                  ON t.biz_type = 'APPOINTMENT_REMIND' AND t.biz_key = CAST(a.id AS CHAR)
                WHERE a.status = 'BOOKED'
                  AND a.appoint_time < NOW()
                  -- 【修改为】W4：同上，DEAD 的提醒任务也要报出来
                  AND (t.id IS NULL OR t.status <> 'SUCCESS')
                LIMIT 100
                """));

        // 5. 订单 PAID 超过 1 分钟，但接单任务缺失或未成功（outbox 漏写 / 任务 DEAD / 卡住）
        result.put("paidWithoutAcceptSuccess", jdbc.queryForList("""
                SELECT o.id AS order_id, o.status, o.pay_time,
                       t.id AS task_id, t.status AS task_status, t.execute_at
                FROM orders o
                LEFT JOIN delay_tasks t
                  ON t.biz_type = 'MERCHANT_ACCEPT_TIMEOUT' AND t.biz_key = CAST(o.id AS CHAR)
                WHERE o.status = 'PAID'
                  AND o.pay_time < NOW() - INTERVAL 1 MINUTE
                  AND (t.id IS NULL OR t.status <> 'SUCCESS')
                LIMIT 100
                """));

        // 6. 【修改为】Tier A：支付回调发现券状态异常时不再回滚支付（原实现会让订单卡在 PAYING），
        // 改为记录后继续；这里把“订单已支付但券不是 USED”的差异报出来，交给人工处理。
        result.put("paidButCouponNotUsed", jdbc.queryForList("""
                SELECT o.id AS order_id, o.status AS order_status,
                       c.id AS coupon_id, c.status AS coupon_status
                FROM orders o
                JOIN coupons c ON c.id = o.coupon_id
                WHERE o.status IN ('PAID', 'ACCEPTED', 'COMPLETED')
                  AND c.status <> 'USED'
                LIMIT 100
                """));

        return result;
    }
}
