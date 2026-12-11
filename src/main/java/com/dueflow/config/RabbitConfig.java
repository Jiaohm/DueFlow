package com.dueflow.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 【修改为】W2 阶段 B 新增：RabbitMQ 拓扑。
 * 交换机、队列都持久化；消息本身在 DelayTaskPublisher 里设为 PERSISTENT。
 * DLX / 死信队列留到 W3。
 */
@Configuration
public class RabbitConfig {

    public static final String EXCHANGE = "dueflow.delay";    // 交换机（按规则转发）
    public static final String QUEUE = "dueflow.delay.task";    //存消息的队列
    public static final String ROUTING_KEY = "task";             //路由编码
    // 【修改为】W3 新增：死信交换机 / 死信队列
    public static final String DLX = "dueflow.delay.dlx";
    public static final String DLQ = "dueflow.delay.dlq";
    public static final String DEAD_ROUTING_KEY = "dead";

    @Bean
    public DirectExchange delayExchange() {
        // 重启后交换机还在（持久化）；不自动删除
        return new DirectExchange(EXCHANGE, true, false);
    }

    @Bean
    public Queue delayQueue() {
        // 队列持久化
        // 【修改为】W3：主队列绑定死信交换机。
        // worker 用 basicNack(requeue=false) 时，消息转到 DLX → DLQ，而不是无限重投。
        return QueueBuilder.durable(QUEUE)
                .deadLetterExchange(DLX)
                .deadLetterRoutingKey(DEAD_ROUTING_KEY)
                .build();
    }

    @Bean
    public Binding delayBinding(@Qualifier("delayQueue") Queue delayQueue,
                                @Qualifier("delayExchange") DirectExchange delayExchange) {
        //绑定交换机和队列，等价于“编码件->对应柜”
        return BindingBuilder.bind(delayQueue).to(delayExchange).with(ROUTING_KEY);
    }

    @Bean
    public DirectExchange delayDlx() {
        return new DirectExchange(DLX, true, false);
    }

    @Bean
    public Queue delayDlq() {
        return QueueBuilder.durable(DLQ).build();
    }

    @Bean
    public Binding delayDlqBinding(@Qualifier("delayDlq") Queue delayDlq,
                                   @Qualifier("delayDlx") DirectExchange delayDlx) {
        return BindingBuilder.bind(delayDlq).to(delayDlx).with(DEAD_ROUTING_KEY);
    }
}
