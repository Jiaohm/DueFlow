package com.dueflow.order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    /** 【修改为】Tier A：原方案只能靠前端防重复，服务端没有幂等回查入口。 */
    @Select("SELECT * FROM orders WHERE user_id=#{userId} AND client_request_id=#{requestId}")
    Order selectByClientRequestId(@Param("userId") Long userId, @Param("requestId") String requestId);

    /**
     * 【修改为】Tier A：并发重复请求撞唯一索引后，必须在 catch 里用“当前读”回查。
     * 原实现如果继续用普通 SELECT，在 REPEATABLE READ 下会复用第一次查询的旧快照，
     * 看不到刚提交的另一条订单，于是回查为 null，最终把重复请求变成 500。
     * FOR UPDATE表示当前读，而不是快照读
     */
    @Select("SELECT * FROM orders WHERE user_id=#{userId} AND client_request_id=#{requestId} FOR UPDATE")
    Order selectByClientRequestIdForUpdate(@Param("userId") Long userId, @Param("requestId") String requestId);

    /**
     * 【修改为】Tier A：按 id 的当前读（锁定读）。
     * 支付回调、退款、接单/完成/取消在 CAS 失败后必须用它回查；
     * 普通 SELECT 在 REPEATABLE READ 下是快照读，可能仍看到旧状态。
     * 支付回调入口也用它，让回调和支付超时/用户取消按订单行锁串行。
     */
    @Select("SELECT * FROM orders WHERE id=#{id} FOR UPDATE")
    Order selectByIdForUpdate(@Param("id") Long id);

    /**
     * 【修改为】W5-B：原 payIfUnpaid 直接把订单改成 PAID，等于“用户自称已付款”。
     * 现在 PAID 只能由支付回调按 payNo 推进；原方法保留但不再使用，便于对照。
     */
    @Update("UPDATE orders SET status='PAID', pay_time=NOW() WHERE id=#{id} AND status='UNPAID'")
    int payIfUnpaid(@Param("id") Long id);

    /** 发起支付：UNPAID → PAYING，并记录本次支付单号 */
    @Update("UPDATE orders SET status='PAYING', pay_no=#{payNo} " +
            "WHERE id=#{id} AND user_id=#{userId} AND status='UNPAID'")
    int markPaying(@Param("id") Long id, @Param("userId") Long userId, @Param("payNo") String payNo);

    /** 支付回调：只有 PAYING 且 payNo 匹配才置 PAID */
    @Update("UPDATE orders SET status='PAID', pay_time=NOW() " +
            "WHERE id=#{id} AND pay_no=#{payNo} AND status='PAYING'")
    int payIfPaying(@Param("id") Long id, @Param("payNo") String payNo);

    @Update("UPDATE orders SET status='ACCEPTED', accept_time=NOW() WHERE id=#{id} AND status='PAID'")
    int acceptIfPaid(@Param("id") Long id);

    /**
     * 条件取消，防误取消
     */
    @Update("UPDATE orders SET status='CANCELED', cancel_time=NOW() WHERE id=#{id} AND status='UNPAID'")
    int cancelIfUnpaid(@Param("id") Long id);

    /**
     * 【原实现】PAID 直接改成 REFUNDED，退款只是一个状态翻转：
     * 外部退款没有失败重试入口，也无法阻止“退款和商家接单”并发时两边都成功。
     * 保留方法仅作对照，业务不再调用。
     */
    @Update("UPDATE orders SET status='REFUNDED', refund_time=NOW() WHERE id=#{id} AND status='PAID'")
    int refundIfPaid(@Param("id") Long id);

    /**
     * 【修改为】Tier A：退款先 CAS 到 REFUNDING，再接商家接单的 CAS（acceptIfPaid 只认 PAID）。
     * 外部退款失败时整个事务回滚，订单回到 PAID，由现有任务重试；成功后 REFUNDING → REFUNDED。
     */
    @Update("UPDATE orders SET status='REFUNDING' WHERE id=#{id} AND status='PAID'")
    int markRefundingIfPaid(@Param("id") Long id);

    @Update("UPDATE orders SET status='REFUNDED', refund_time=NOW() WHERE id=#{id} AND status='REFUNDING'")
    int markRefunded(@Param("id") Long id);

    /**
     * 【修改为】W5-B：用户主动取消。
     * 原 cancelIfUnpaid 只允许 UNPAID；发起支付后超时会把订单卡在 PAYING，
     * 这里连 PAYING 一起取消，晚到的支付回调由 payNotify 自动退款。
     */
    @Update("UPDATE orders SET status='CANCELED', cancel_time=NOW() " +
            "WHERE id=#{id} AND user_id=#{userId} AND status IN ('UNPAID', 'PAYING')")
    int cancelIfUnpaidOrPaying(@Param("id") Long id, @Param("userId") Long userId);

    /** ACCEPTED → COMPLETED，订单闭环终点 */
    @Update("UPDATE orders SET status='COMPLETED' WHERE id=#{id} AND user_id=#{userId} AND status='ACCEPTED'")
    int completeIfAccepted(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * 【原实现】已取消但收到支付成功回调，直接 CANCELED → REFUNDED；
     * 同样没有外部退款失败的重试入口。保留作对照，业务不再调用。
     */
    @Update("UPDATE orders SET status='REFUNDED', refund_time=NOW() WHERE id=#{id} AND status='CANCELED'")
    int refundIfCanceled(@Param("id") Long id);

    /** 【修改为】Tier A：晚到支付退款也先 CANCELED → REFUNDING，再调外部退款。 */
    @Update("UPDATE orders SET status='REFUNDING' WHERE id=#{id} AND status='CANCELED'")
    int markRefundingIfCanceled(@Param("id") Long id);
}
