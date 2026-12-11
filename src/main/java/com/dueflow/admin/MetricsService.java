package com.dueflow.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 【修改为】W4 新增：最小指标。
 * 不引入 Prometheus；用 SQL 聚合 + 最近 1 小时、最近 1000 条 SUCCESS 日志算 lag 分位数。
 * 限定 1 小时是为了避免历史测试数据（比如 W1 遗留的过期任务）把 p99 拉爆。
 */
@Service
@RequiredArgsConstructor
public class MetricsService {

    private final JdbcTemplate jdbc;

    public Map<String, Object> metrics() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("checkedAt", LocalDateTime.now());

        Map<String, Long> taskCounts = new LinkedHashMap<>();
        for (String status : List.of("PENDING", "CLAIMED", "SUCCESS", "DEAD")) {
            taskCounts.put(status, 0L);
        }
        jdbc.query("SELECT status, COUNT(*) AS cnt FROM delay_tasks GROUP BY status",
                rs -> {
                    taskCounts.put(rs.getString("status"), rs.getLong("cnt"));
                });
        result.put("tasks", taskCounts);
        // 异常计数
        result.put("retryTasks", jdbc.queryForObject(
                "SELECT COUNT(*) FROM delay_tasks WHERE retry_count > 0", Long.class));
        result.put("deadTasks", jdbc.queryForObject(
                "SELECT COUNT(*) FROM delay_tasks WHERE status = 'DEAD'", Long.class));
        result.put("dlqLogs", jdbc.queryForObject(
                "SELECT COUNT(*) FROM delay_task_logs WHERE status = 'DLQ'", Long.class));

        // lag = 任务从"到点"到"真正执行完"花了多久
        List<Double> lags = jdbc.queryForList("""
                SELECT TIMESTAMPDIFF(MICROSECOND, t.execute_at, l.created_at) / 1000.0 AS lag_ms
                FROM delay_task_logs l
                JOIN delay_tasks t ON t.id = l.task_id
                WHERE l.status = 'SUCCESS' AND l.created_at >= t.execute_at
                  AND l.created_at >= NOW() - INTERVAL 1 HOUR
                ORDER BY l.id DESC
                LIMIT 1000
                """, Double.class);
        result.put("lagMs", lagStats(lags));

        return result;
    }

    private Map<String, Object> lagStats(List<Double> lags) {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("sample", lags.size());
        if (lags.isEmpty()) {
            return stats;
        }
        List<Double> sorted = lags.stream().sorted().toList();
        // 指标比例，p50表示中位数，p95表示95% 的任务比这个值快，p99表示	99% 的任务比这个值快
        stats.put("avg", round(sorted.stream().mapToDouble(Double::doubleValue).average().orElse(0)));
        stats.put("p50", round(percentile(sorted, 0.50)));
        stats.put("p95", round(percentile(sorted, 0.95)));
        stats.put("p99", round(percentile(sorted, 0.99)));
        stats.put("max", round(sorted.get(sorted.size() - 1)));
        return stats;
    }

    private double percentile(List<Double> sorted, double p) {
        int idx = (int) Math.ceil(p * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(idx, sorted.size() - 1)));
    }

    private double round(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
