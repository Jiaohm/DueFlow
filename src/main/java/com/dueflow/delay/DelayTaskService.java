package com.dueflow.delay;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DelayTaskService {

    private final DelayTaskMapper taskMapper;
    private final ObjectMapper objectMapper;

    /**
     * 必须和业务写操作在同一个事务里调用，任务表就是 outbox。
     * 统一写任务表（序列化 payload）
     */
    @Transactional
    public DelayTask create(DelayTask.Type type, String bizKey,
                            LocalDateTime executeAt, Map<String, Object> payload) {
        DelayTask task = new DelayTask();
        task.setBizType(type.name());
        task.setBizKey(bizKey);
        task.setExecuteAt(executeAt);
        task.setStatus(DelayTask.Status.PENDING.name());
        task.setRetryCount(0);
        task.setMaxRetry(5);
        task.setPayload(toJson(payload));
        // 【修改为】W4：traceId 从 HTTP filter 的 MDC 带到任务表；worker 执行时再回填 MDC
        task.setTraceId(MDC.get("traceId"));
        taskMapper.insert(task);
        return task;
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);   // "{\"couponId\": 3}"
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("payload 序列化失败", e);
        }
    }
}
