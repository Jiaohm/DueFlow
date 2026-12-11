package com.dueflow.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 把 application.yml 里 dueflow: 下面的配置，按名字自动塞进这个对象，
 * 然后任何地方 @RequiredArgsConstructor 注入它就能读。
 * 用 record 是因为配置是只读的，构造完不该再改。
 */
@ConfigurationProperties(prefix = "dueflow")
public record DemoProperties(
        Duration payTimeout,
        Duration acceptTimeout,
        Duration reminderAhead,
        Duration couponExpire,
        Scheduler scheduler,
        Merchant merchant,
        String adminToken,
        boolean mockPayEnabled,
        int refundFailTimes
) {
    public record Merchant(Long userId, Long shopId) {
    }

    public record Scheduler(
            boolean enabled,
            int batchSize,
            long fixedDelayMs,
            long refillIntervalMs,
            Duration refillWindow,
            int refillBatchSize,
            long duePollIntervalMs,
            String zsetKey,
            Duration claimTimeout,
            long compensateIntervalMs
    ) {
    }
}
