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
     * 查未来窗口内所有 PENDING 任务（含已经到期的），按 execute_at 升序。
     * 只查 id/execute_at，避免把 payload 等字段也灌进内存。
     */
    @Select("SELECT id, execute_at FROM delay_tasks WHERE status='PENDING' AND execute_at <= #{until} " +
            "ORDER BY execute_at LIMIT #{limit}")
    List<DelayTask> findPendingWithin(@Param("until") LocalDateTime until, @Param("limit") int limit);


    // 如果retry后DB里到期时间会延后，但是redis里还是旧时间，不再次核实时间会导致提前执行，退避机制彻底失败
    @Update("UPDATE delay_tasks SET status='CLAIMED', claim_time=NOW(3) " +
            "WHERE id=#{id} AND status='PENDING' AND execute_at <= NOW(3)")
    int claim(@Param("id") Long id);

    /**
     * claim 成功但 publish 失败时，把任务退回 PENDING，
     */
    @Update("UPDATE delay_tasks SET status='PENDING', claim_time=NULL " +
            "WHERE id=#{id} AND status='CLAIMED'")
    int releaseClaim(@Param("id") Long id);

    /**
     * 手动重放。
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

    @Update("UPDATE delay_tasks SET status='PENDING', claim_time=NULL " +
            "WHERE status='CLAIMED' AND claim_time < #{before}")
    int resetStaleClaims(@Param("before") LocalDateTime before);
}
