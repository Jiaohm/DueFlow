package com.dueflow.order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    /** 原方案只能靠前端防重复，服务端没有幂等回查入口。 */
    @Select("SELECT * FROM orders WHERE user_id=#{userId} AND client_request_id=#{requestId}")
    Order selectByClientRequestId(@Param("userId") Long userId, @Param("requestId") String requestId);

    /**
     * FOR UPDATE表示当前读，而不是快照读
     */
    @Select("SELECT * FROM orders WHERE user_id=#{userId} AND client_request_id=#{requestId} FOR UPDATE")
    Order selectByClientRequestIdForUpdate(@Param("userId") Long userId, @Param("requestId") String requestId);

    /**
     * 按 id 的当前读（锁定读）。
     */
    @Select("SELECT * FROM orders WHERE id=#{id} FOR UPDATE")
    Order selectByIdForUpdate(@Param("id") Long id);

    /**
     * 现在 PAID 只能由支付回调按 payNo 推进；原方法保留但不再使用，便于对照。
     */
    @Update("UPDATE orders SET status='PAID', pay_time=NOW() WHERE id=#{id} AND status='UNPAID'")
    int payIfUnpaid(@Param("id") Long id);

    @Update("UPDATE orders SET status='PAYING', pay_no=#{payNo} " +
            "WHERE id=#{id} AND user_id=#{userId} AND status='UNPAID'")
    int markPaying(@Param("id") Long id, @Param("userId") Long userId, @Param("payNo") String payNo);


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


    @Update("UPDATE orders SET status='REFUNDED', refund_time=NOW() WHERE id=#{id} AND status='PAID'")
    int refundIfPaid(@Param("id") Long id);

    /**
     * 外部退款失败时整个事务回滚，订单回到 PAID，由现有任务重试；成功后 REFUNDING → REFUNDED。
     */
    @Update("UPDATE orders SET status='REFUNDING' WHERE id=#{id} AND status='PAID'")
    int markRefundingIfPaid(@Param("id") Long id);

    @Update("UPDATE orders SET status='REFUNDED', refund_time=NOW() WHERE id=#{id} AND status='REFUNDING'")
    int markRefunded(@Param("id") Long id);


    @Update("UPDATE orders SET status='CANCELED', cancel_time=NOW() " +
            "WHERE id=#{id} AND user_id=#{userId} AND status IN ('UNPAID', 'PAYING')")
    int cancelIfUnpaidOrPaying(@Param("id") Long id, @Param("userId") Long userId);

    /** ACCEPTED → COMPLETED，订单闭环终点 */
    @Update("UPDATE orders SET status='COMPLETED' WHERE id=#{id} AND user_id=#{userId} AND status='ACCEPTED'")
    int completeIfAccepted(@Param("id") Long id, @Param("userId") Long userId);


    @Update("UPDATE orders SET status='REFUNDED', refund_time=NOW() WHERE id=#{id} AND status='CANCELED'")
    int refundIfCanceled(@Param("id") Long id);

    /** 晚到支付退款也先 CANCELED → REFUNDING，再调外部退款。 */
    @Update("UPDATE orders SET status='REFUNDING' WHERE id=#{id} AND status='CANCELED'")
    int markRefundingIfCanceled(@Param("id") Long id);
}
