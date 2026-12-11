package com.dueflow.delay;

import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
public class DelayTaskExecutor {

    private final Map<DelayTask.Type, TaskHandler> handlers;
    private final DelayTaskMapper taskMapper;
    private final DelayTaskLogMapper logMapper;

    public DelayTaskExecutor(List<TaskHandler> handlerList,
                             DelayTaskMapper taskMapper,
                             DelayTaskLogMapper logMapper) {
        // 即得到一个"类型->策略"的map
        this.handlers = handlerList.stream()
                .collect(Collectors.toUnmodifiableMap(TaskHandler::type, Function.identity()));
        this.taskMapper = taskMapper;
        this.logMapper = logMapper;
    }

    /**
     * 分发 + 重试 + 写日志
     */
    public void execute(DelayTask task) {
        long start = System.currentTimeMillis();

        DelayTask.Type type;
        try {
            // 字符串 → 枚举，，编译期就能查出拼写错误，不会有魔法字符串
            type = DelayTask.Type.valueOf(task.getBizType());
        } catch (IllegalArgumentException e) {
            markDead(task, "unknown biz type: " + task.getBizType());
            safeLog(task, "DEAD", "unknown biz type", System.currentTimeMillis() - start);
            return;
        }

        TaskHandler handler = handlers.get(type);
        if (handler == null) {
            markDead(task, "no handler for " + type);
            safeLog(task, "DEAD", "no handler", System.currentTimeMillis() - start);
            return;
        }

        try {
            handler.handle(task);        // 执行延迟任务，即handle下四个场景
            taskMapper.finish(task.getId(), DelayTask.Status.SUCCESS.name(), null);
            safeLog(task, "SUCCESS", null, System.currentTimeMillis() - start);
        } catch (Exception e) {
            log.error("task {} failed, bizType={}", task.getId(), task.getBizType(), e);
            int retryCount = task.getRetryCount() == null ? 0 : task.getRetryCount();
            int maxRetry = task.getMaxRetry() == null ? 5 : task.getMaxRetry();
            int nextAttempt = retryCount + 1;
            String error = trim(e.getMessage());

            if (nextAttempt > maxRetry) {
                taskMapper.markDead(task.getId(), error);
                safeLog(task, "DEAD", error, System.currentTimeMillis() - start);
            } else {
                long backoffMs = Math.min(60_000, (1L << Math.min(nextAttempt, 6)) * 1000)
                        + ThreadLocalRandom.current().nextLong(0, 1000);
                // 稍会再次尝试
                taskMapper.scheduleRetry(task.getId(),
                        LocalDateTime.now().plusNanos(backoffMs * 1_000_000L), error);
                safeLog(task, "RETRY", error, System.currentTimeMillis() - start);
            }
        }
    }

    private void markDead(DelayTask task, String error) {
        taskMapper.markDead(task.getId(), trim(error));
    }

    private void safeLog(DelayTask task, String status, String error, long costMs) {
        try {
            DelayTaskLog entry = new DelayTaskLog();
            entry.setTaskId(task.getId());
            entry.setAttempt((task.getRetryCount() == null ? 0 : task.getRetryCount()) + 1);
            entry.setStatus(status);
            entry.setError(trim(error));
            entry.setCostMs(costMs);
            entry.setTraceId(MDC.get("traceId"));
            logMapper.insert(entry);
        } catch (Exception e) {
            log.warn("failed to write task log, taskId={}", task.getId(), e);
        }
    }

    private String trim(String value) {
        if (value == null) {
            return null;
        }
        return value.substring(0, Math.min(value.length(), 500));
    }
}
