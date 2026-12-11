package com.dueflow.delay;

import com.dueflow.config.RabbitConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * 【修改为】W2 阶段 B 新增：只把 taskId 发到 MQ。
 * worker 会回读 DB，所以消息里不携带业务状态，避免旧消息覆盖新状态。
 *
 * 【修改为】W3 阶段：加 publisher confirm + returns。
 * - confirm：broker ack 才认为发布成功；nack/超时就 releaseClaim。
 * - returns：消息不可路由（比如 binding 被删）时 broker 会退回；这里直接 releaseClaim，
 *   避免“convertAndSend 正常返回、任务却卡在 CLAIMED”。
 *
 * 【修改为】W4 优化：confirm 改成异步。
 * 原实现 get(3s) 会把 scheduler 单线程卡在每一条消息上；
 * 现在挂 whenComplete 回调，只有 nack/超时才 releaseClaim，scheduler 继续发下一条。
 */
@Slf4j
@Component
public class DelayTaskPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final DelayTaskMapper taskMapper;

    public DelayTaskPublisher(RabbitTemplate rabbitTemplate, DelayTaskMapper taskMapper) {
        this.rabbitTemplate = rabbitTemplate;
        this.taskMapper = taskMapper;
        // 需要 spring.rabbitmq.template.mandatory=true 才会触发 returns
        // 消息到了交换机，但没有队列要它，confirm 的 ack 只代表“交换机收到了”，不代表“进了队列”
        // 这个return是异步的，抛不回 publish() 的调用栈
        rabbitTemplate.setReturnsCallback(returned -> {
            String body = new String(returned.getMessage().getBody(), StandardCharsets.UTF_8);
            log.error("message returned: replyCode={}, replyText={}, taskId={}",
                    returned.getReplyCode(), returned.getReplyText(), body);
            try {
                taskMapper.releaseClaim(Long.valueOf(body));
                log.warn("returned task {} released to PENDING", body);
            } catch (Exception e) {
                log.warn("release returned task {} failed", body, e);
            }
        });
    }

    /**
     * 原来的写法只能表示把消息写进 TCP 缓冲区，然后返回。但是不知道网络包有没有丢，broker 有没有收下，只是以为发出去了。
     */
    public void publish(Long taskId) {
        CorrelationData correlation = new CorrelationData(String.valueOf(taskId));
        rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.ROUTING_KEY,
                String.valueOf(taskId),
                message -> {
                    message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                    return message;
                },
                correlation);     // 把回执单交给 RabbitTemplate
        // 【修改为】W4 优化：原实现是 correlation.getFuture().get(3, TimeUnit.SECONDS) 同步等待，
        // 每条消息都阻塞 scheduler；现在改成异步回调，只有失败才 releaseClaim。
        CompletableFuture<CorrelationData.Confirm> future = correlation.getFuture();
        if (future == null) {
            throw new IllegalStateException("publisher confirms not enabled");
        }
        future.orTimeout(3, TimeUnit.SECONDS).whenComplete((confirm, ex) -> {
            if (ex != null || confirm == null || !confirm.isAck()) {
                log.error("publish not confirmed taskId={}, reason={}", taskId,
                        ex == null ? (confirm == null ? "null confirm" : confirm.getReason()) : ex.getMessage());
                try {
                    taskMapper.releaseClaim(taskId);
                } catch (Exception e) {
                    log.warn("release unconfirmed task {} failed", taskId, e);
                }
            }
        });
    }
}
