package com.dueflow.delay;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface DelayTaskMapper extends BaseMapper<DelayTask> {

    // NOW(3)表示毫秒级别，这里走索引idx_delay_due(status, execute_at)
    @Select("SELECT * FROM delay_tasks WHERE status='PENDING' AND execute_at <= NOW(3) " +
            "ORDER BY execute_at LIMIT #{limit}")
    List<DelayTask> findDue(@Param("limit") int limit);      // 一次最多处理100条

    /**
     * 【修改为】W2 阶段 A 新增：refill 用。
     * 查未来窗口内所有 PENDING 任务（含已经到期的），按 execute_at 升序。
     * 只查 id/execute_at，避免把 payload 等字段也灌进内存。
     */
    @Select("SELECT id, execute_at FROM delay_tasks WHERE status='PENDING' AND execute_at <= #{until} " +
            "ORDER BY execute_at LIMIT #{limit}")
    List<DelayTask> findPendingWithin(@Param("until") LocalDateTime until, @Param("limit") int limit);

    /**
     * 抢占，防重复执行。
     * 原来只判断 status='PENDING'：
     * UPDATE delay_tasks SET status='CLAIMED', claim_time=NOW(3)
     * WHERE id=#{id} AND status='PENDING'
     * 为什么改：ZSet score 可能因为 retry 改期而变旧，只判断 status 会提前执行；
     * 加上 execute_at <= NOW(3) 后，是否到期仍以 DB 时间为准，ZSet 只负责加速。
     */
    // 如果retry后DB里到期时间会延后，但是redis里还是旧时间，不再次核实时间会导致提前执行，退避机制彻底失败
    @Update("UPDATE delay_tasks SET status='CLAIMED', claim_time=NOW(3) " +
            "WHERE id=#{id} AND status='PENDING' AND execute_at <= NOW(3)")
    int claim(@Param("id") Long id);

    /**
     * claim 成功但 publish 失败时，把任务退回 PENDING，
     * 等 refill/fallback 重新发布。不是业务失败，所以不动 retry_count。
     */
    @Update("UPDATE delay_tasks SET status='PENDING', claim_time=NULL " +
            "WHERE id=#{id} AND status='CLAIMED'")
    int releaseClaim(@Param("id") Long id);

    /**
     * 手动重放。
     * 只允许 PENDING/CLAIMED/DEAD；SUCCESS 不允许重复执行。
     * retry_count 必须归零，否则 DEAD 任务一重放就再次超限。
     */
    @Update("UPDATE delay_tasks SET status='PENDING', retry_count=0, claim_time=NULL, " +
            "execute_at=NOW(3), last_error=NULL " +
            "WHERE id=#{id} AND status IN ('PENDING','CLAIMED','DEAD')")
    int replay(@Param("id") Long id);

    @Update("UPDATE delay_tasks SET status=#{status}, last_error=#{error} " +
            "WHERE id=#{id} AND status='CLAIMED'")
    int finish(@Param("id") Long id, @Param("status") String status, @Param("error") String error);

    @Update("UPDATE delay_tasks SET status='PENDING', execute_at=#{executeAt}, " +
            "retry_count=retry_count+1, claim_time=NULL, last_error=#{error} " +
            "WHERE id=#{id} AND status='CLAIMED'")
    int scheduleRetry(@Param("id") Long id,
                      @Param("executeAt") LocalDateTime executeAt,
                      @Param("error") String error);

    @Update("UPDATE delay_tasks SET status='DEAD', last_error=#{error} " +
            "WHERE id=#{id} AND status='CLAIMED'")
    int markDead(@Param("id") Long id, @Param("error") String error);

    /**
     * 它的用途是：任务被 claim 后进程崩了，status 永远停在 CLAIMED，
     * 靠它把超时的 claim 重置回 PENDING。这是 W2/W3 的活。
     */
    @Update("UPDATE delay_tasks SET status='PENDING', claim_time=NULL " +
            "WHERE status='CLAIMED' AND claim_time < #{before}")
    int resetStaleClaims(@Param("before") LocalDateTime before);
}
