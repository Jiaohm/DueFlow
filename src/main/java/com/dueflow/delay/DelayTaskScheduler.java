package com.dueflow.delay;

import com.dueflow.config.DemoProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "dueflow.scheduler", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class DelayTaskScheduler {

    private final DelayTaskMapper taskMapper;
    // 【修改为】W2 阶段 B：调度器不再执行 handler，只负责 claim + 发 MQ；执行交给 DelayTaskWorker
    // private final DelayTaskExecutor executor;
    private final DelayTaskPublisher publisher;
    private final DemoProperties properties;
    private final StringRedisTemplate redisTemplate;

    /*
     * 【修改为】W1 的原实现（只保留作对比，不再调用）：
     * 每秒扫一次 DB 到期任务，claim 成功后同步执行。
     * 问题：精度 = 1s、DB 每秒扫描、执行与调度同线程（一个慢任务阻塞全轮）。
     *
     * @Scheduled(fixedDelayString = "${dueflow.scheduler.fixed-delay-ms:1000}")
     * public void poll() {
     *     List<DelayTask> dueTasks = taskMapper.findDue(properties.scheduler().batchSize());
     *     if (dueTasks.isEmpty()) {
     *         return;
     *     }
     *     for (DelayTask task : dueTasks) {
     *         if (taskMapper.claim(task.getId()) == 1) {
     *             executor.execute(task);
     *         }
     *     }
     *     log.info("polled {} due tasks", dueTasks.size());
     * }
     */

    /** 最近一次 Redis 轮询失败告警时间，避免 Redis 宕机时每 200ms 刷一条日志 */
    private volatile long lastRedisWarnAt = 0;

    /**
     * DB → Redis ZSet 定时灌入。
     * 每 5 秒把未来 24h 内到期的 PENDING 任务写进 ZSet，member=taskId，score=execute_at 毫秒。
     * 为什么不在创建任务时直接 ZADD：业务事务还没提交时写 Redis，回滚会留下幽灵任务；
     * 交给 refill 幂等重灌（ZADD 会更新 score），Redis 丢了也能重建。
     */
    @Scheduled(fixedDelayString = "${dueflow.scheduler.refill-interval-ms:5000}")
    public void refill() {       // DB → Redis
        try {
            String key = properties.scheduler().zsetKey();
            // 窗口边界，24小时
            LocalDateTime until = LocalDateTime.now().plus(properties.scheduler().refillWindow());
            // 查DB，(24 小时内（含已到期）)
            List<DelayTask> tasks = taskMapper.findPendingWithin(until,
                    properties.scheduler().refillBatchSize());
            // 逐条写redis（key，member = taskId，score = 到期毫秒时间戳）
            for (DelayTask task : tasks) {
                redisTemplate.opsForZSet().add(key, String.valueOf(task.getId()), score(task.getExecuteAt()));
            }
            if (!tasks.isEmpty()) {
                log.info("refilled {} pending tasks into {}", tasks.size(), key);
            }
        } catch (Exception e) {
            // Redis 挂了不能让调度器停：DB 兜底扫描仍然会执行到期任务
            // 留给fallbackScan 继续兜底
            log.warn("refill failed, DB fallback still works: {}", e.getMessage());
        }
    }

    /**
     * 从 ZSet 取到期任务，claim 成功后发 MQ，由 worker 执行。
     * 顺序：claim → publish → ZREM。claim 保证多实例只有一个赢家；
     * claim 后崩溃的窗口留给 W3 的 CLAIMED 超时补偿。
     */
    @Scheduled(fixedDelayString = "${dueflow.scheduler.due-poll-interval-ms:200}")
    public void pollDue() {           // Redis → MQ
        String key = properties.scheduler().zsetKey();
        Set<String> ids;
        try {
            // 取出目前为止的过期任务
            ids = redisTemplate.opsForZSet().rangeByScore(key, 0,
                    System.currentTimeMillis(), 0, properties.scheduler().batchSize());
        } catch (Exception e) {
            // Redis 不可用时直接返回，fallbackScan 会每 5s 扫 DB 兜底
            long now = System.currentTimeMillis();
            if (now - lastRedisWarnAt > 5000) {
                lastRedisWarnAt = now;
                log.warn("zset poll failed, DB fallback will cover: {}", e.getMessage());
            }
            return;
        }
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (String id : ids) {
            try {
                Long taskId = Long.valueOf(id);
                if (taskMapper.claim(taskId) == 1) {   // 抢到了
                    try {
                        // 发到消息队列
                        publisher.publish(taskId);
                    } catch (Exception e) {
                        // 发布失败：退回 PENDING，等 refill（≤5s）重新发布；
                        // 任务仍是真相源，MQ 只是通道
                        log.error("publish task {} failed, release claim", taskId, e);
                        taskMapper.releaseClaim(taskId);    // CLAIMED → PENDING
                        // MQ 不可用时不要在一个 batch 里连续重试 100 次（每次连接超时 3s）；
                        // 中断本轮，剩余任务留在 ZSet/DB，下一轮再试（熔断/退避 W3）
                        redisTemplate.opsForZSet().remove(key, id);   // 否则会一直拿到该任务
                        break;   // 中断本轮
                    }
                }
                redisTemplate.opsForZSet().remove(key, id);
            } catch (Exception e) {
                log.error("poll due task {} failed", id, e);
                removeQuietly(key, id);
            }
        }
        log.info("zset polled {} due tasks", ids.size());
    }

    /**
     * DB 轮询保留为兜底：每 5s 扫一次 DB。
     * 用途：Redis 被 FLUSHDB / Redis 宕机 / ZSet 尚未灌入时，任务仍然不丢。
     * 与 ZSet 主链路共用 claim CAS，所以两条路同时跑也不会重复执行。
     * 兜底拿到任务后同样发 MQ，不直接执行，保证 worker 是唯一执行入口。
     */
    @Scheduled(fixedDelayString = "${dueflow.scheduler.fixed-delay-ms:5000}")
    public void fallbackScan() {         // DB 兜底 → MQ
        // 直接从DB查过期任务
        List<DelayTask> dueTasks = taskMapper.findDue(properties.scheduler().batchSize());
        for (DelayTask task : dueTasks) {
            try {
                if (taskMapper.claim(task.getId()) == 1) {
                    try {
                        publisher.publish(task.getId());
                    } catch (Exception e) {
                        log.error("publish fallback task {} failed, release claim", task.getId(), e);
                        taskMapper.releaseClaim(task.getId());
                        // 同上：MQ 异常时中断本轮，避免整批任务逐个等连接超时
                        break;
                    }
                }
            } catch (Exception e) {
                log.error("fallback task {} failed", task.getId(), e);
            }
        }
        if (!dueTasks.isEmpty()) {
            log.info("fallback polled {} due tasks", dueTasks.size());
        }
    }

    /**
     * 【修改为】W3 新增：CLAIMED 超时补偿。
     * 调度器 claim 后、publish 前崩溃，任务会永远停在 CLAIMED；
     * 这里把 claim_time 超过阈值的任务重置回 PENDING，refill/fallback 会重新灌入并发布。
     * 阈值必须大于 handler 最长执行时间，否则会把仍在执行的任务重置
     * （业务 CAS 能防重复副作用，但会重复执行）。
     */
    @Scheduled(fixedDelayString = "${dueflow.scheduler.compensate-interval-ms:30000}")
    public void compensateStaleClaims() {              // 重置卡住的 CLAIMED
        try {
            LocalDateTime before = LocalDateTime.now().minus(properties.scheduler().claimTimeout());
            int reset = taskMapper.resetStaleClaims(before);
            if (reset > 0) {
                log.warn("reset {} stale CLAIMED tasks (claim_time < {})", reset, before);
            }
        } catch (Exception e) {
            log.error("compensate stale claims failed", e);
        }
    }

    private double score(LocalDateTime time) {
        return time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private void removeQuietly(String key, String id) {
        try {
            redisTemplate.opsForZSet().remove(key, id);
        } catch (Exception e) {
            log.warn("failed to remove task {} from zset", id, e);
        }
    }
}
