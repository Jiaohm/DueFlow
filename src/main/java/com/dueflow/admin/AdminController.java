package com.dueflow.admin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dueflow.common.BizException;
import com.dueflow.delay.DelayTask;
import com.dueflow.delay.DelayTaskLog;
import com.dueflow.delay.DelayTaskLogMapper;
import com.dueflow.delay.DelayTaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final DelayTaskMapper taskMapper;
    private final DelayTaskLogMapper logMapper;
    private final ReconcileService reconcileService;
    private final MetricsService metricsService;

    @GetMapping("/tasks")
    public List<DelayTask> tasks(@RequestParam(required = false) String status,
                                 @RequestParam(required = false) String bizType) {
        LambdaQueryWrapper<DelayTask> query = new LambdaQueryWrapper<>();
        query.eq(StringUtils.hasText(status), DelayTask::getStatus, status)
                .eq(StringUtils.hasText(bizType), DelayTask::getBizType, bizType)
                .orderByDesc(DelayTask::getId)
                .last("LIMIT 100");
        return taskMapper.selectList(query);
    }

    @GetMapping("/tasks/{taskId}/logs")
    public List<DelayTaskLog> logs(@PathVariable Long taskId) {
        return logMapper.selectList(new LambdaQueryWrapper<DelayTaskLog>()
                .eq(DelayTaskLog::getTaskId, taskId)
                .orderByAsc(DelayTaskLog::getId));
    }

    /**
     * 手动重放 PENDING/CLAIMED/DEAD 任务。
     */
    @PostMapping("/tasks/{taskId}/replay")
    public Map<String, Object> replay(@PathVariable Long taskId) {
        int updated = taskMapper.replay(taskId);
        if (updated == 0) {
            throw new BizException("任务不存在或当前状态不可重放（SUCCESS 不允许重放）");
        }
        DelayTaskLog entry = new DelayTaskLog();
        entry.setTaskId(taskId);
        entry.setAttempt(0);
        entry.setStatus("REPLAY");
        entry.setCostMs(0L);
        logMapper.insert(entry);
        return Map.<String, Object>of("taskId", taskId, "status", "PENDING");
    }


    @GetMapping("/dlq")
    public List<DelayTaskLog> dlq() {
        return logMapper.selectList(new LambdaQueryWrapper<DelayTaskLog>()
                .eq(DelayTaskLog::getStatus, "DLQ")
                .orderByDesc(DelayTaskLog::getId)
                .last("LIMIT 100"));
    }

    /**
     * 只读对账。返回 5 类差异，不自动修复。
     */
    @GetMapping("/reconcile")
    public Map<String, Object> reconcile() {
        return reconcileService.reconcile();
    }

    @GetMapping("/metrics")
    public Map<String, Object> metrics() {
        return metricsService.metrics();
    }
}
