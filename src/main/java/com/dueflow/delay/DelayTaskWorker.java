package com.dueflow.delay;

import com.dueflow.config.RabbitConfig;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 项目的唯一执行入口。
 * 收到 taskId 后回读 DB：只有 CLAIMED 才执行；重复消息（SUCCESS/DEAD/PENDING）直接 ack 跳过。

 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DelayTaskWorker {

    private final DelayTaskMapper taskMapper;
    private final DelayTaskExecutor executor;
    private final DelayTaskLogMapper logMapper;

    @RabbitListener(queues = RabbitConfig.QUEUE)   // 表示盯着这个队列，来消息就调用该方法
    public void onMessage(String taskId,
                          Channel channel,
                          @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        DelayTask task;
        try {
            task = taskMapper.selectById(Long.valueOf(taskId));
        } catch (NumberFormatException e) {
            log.warn("bad taskId message: {}", taskId);
            channel.basicNack(deliveryTag, false, false);   // requeue=false → DLX → DLQ
            return;
        } catch (Exception e) {
            // DB 侧的 CLAIMED 任务由 compensateStaleClaims 重置后重新发布
            log.error("load task {} failed, dead-letter", taskId, e);
            channel.basicNack(deliveryTag, false, false);
            return;
        }
        if (task != null && task.getTraceId() != null) {
            MDC.put("traceId", task.getTraceId());
        }
        try {
            // 只有是CLAIMED才是授权。
            if (task == null || !DelayTask.Status.CLAIMED.name().equals(task.getStatus())) {  // status != "CLAIMED"
                // 重复投递：第一次已经执行完（SUCCESS/DEAD）或已退回 PENDING，直接跳过
                log.info("skip duplicate/stale message taskId={}, status={}",
                        taskId, task == null ? "NOT_FOUND" : task.getStatus());
                channel.basicAck(deliveryTag, false);     // 确认消费，不再投递，从队里删除
                // 因为这里如果返回nack，又会立刻投给worker，此时还是pending会一直死循环，即毒丸消息
                return;
            }

            try {
                executor.execute(task);
                channel.basicAck(deliveryTag, false);    //  "处理完成了，可以把这条删掉"
            } catch (Exception e) {
                // 这里转 DLQ，避免无限重投；DB 任务最终由补偿/重放恢复
                log.error("execute task {} failed, dead-letter", taskId, e);
                channel.basicNack(deliveryTag, false, false);
            }
        } finally {
            MDC.remove("traceId");
        }
    }

    /**
     * DLQ 审计消费者。
     * 主队列 basicNack(requeue=false) 后，消息经 DLX 进 DLQ；
     */
    @RabbitListener(queues = RabbitConfig.DLQ)
    public void onDeadLetter(Message message, Channel channel,
                             @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        String reason = reason(message);
        long taskId = 0L;
        try {
            taskId = Long.parseLong(body);
        } catch (NumberFormatException ignored) {
            // 格式错误的消息没有对应任务，task_id 记 0，仍然保留审计记录
        }
        try {
            if (taskId > 0) {
                DelayTask task = taskMapper.selectById(taskId);
                if (task != null && task.getTraceId() != null) {
                    MDC.put("traceId", task.getTraceId());
                }
            }
            log.error("dead-letter message: taskId={}, reason={}", body, reason);
            DelayTaskLog entry = new DelayTaskLog();
            entry.setTaskId(taskId);
            entry.setAttempt(0);
            entry.setStatus("DLQ");
            entry.setError(trim(reason + " body=" + body));
            entry.setCostMs(0L);
            entry.setTraceId(MDC.get("traceId"));
            logMapper.insert(entry);
        } catch (Exception e) {
            // 审计落库失败也不能让 DLQ 无限重投；DB 任务与补偿仍是真相源
            log.warn("failed to persist DLQ log, body={}", body, e);
        } finally {
            MDC.remove("traceId");
        }
        channel.basicAck(deliveryTag, false);
    }

    private String reason(Message message) {
        List<Map<String, ?>> xDeath = message.getMessageProperties().getXDeathHeader();
        if (xDeath != null && !xDeath.isEmpty()) {
            Object reason = xDeath.get(0).get("reason");
            if (reason != null) {
                return reason.toString();
            }
        }
        return "dead-lettered";
    }

    private String trim(String value) {
        return value.substring(0, Math.min(value.length(), 500));
    }
}
