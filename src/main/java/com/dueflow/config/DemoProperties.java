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
        // 【修改为】Tier A：原方案没有商家身份配置，Accept 只按 orderId 改状态，
        // 任意登录用户都能接任意店铺的订单。这里先配置单商家/单店铺，做最小归属校验。
        Merchant merchant,
        // 【修改为】Tier A：原方案任意登录用户都能 POST /api/coupons 自己发券，
        // 等于可以自己印钱。这里加管理端共享 token，仅本地 demo 使用。
        String adminToken,
        // 【修改为】Tier A：演示用支付/退款开关；生产环境应关闭 mock 接口。
        boolean mockPayEnabled,
        // 【修改为】Tier A：mock 退款前 N 次失败，用来演示已有任务重试/DEAD/replay。
        int refundFailTimes
) {
    // 【修改为】Tier A：单商家/单店铺的最小身份配置，真实多商家应建 shops.merchant_id。
    public record Merchant(Long userId, Long shopId) {
    }

    // 【修改为】原 W1 配置只有 enabled / batchSize / fixedDelayMs：
    // public record Scheduler(boolean enabled, int batchSize, long fixedDelayMs) {
    // }
    // W2 增加 Redis ZSet 近窗口调度参数；fixedDelayMs 复用为 DB 兜底扫描间隔。
    // W3 增加 CLAIMED 超时补偿参数：claimTimeout 必须大于 handler 最长执行时间，
    // 否则会把仍在执行的任务重置（业务 CAS 能防重复副作用，但会重复执行）。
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
