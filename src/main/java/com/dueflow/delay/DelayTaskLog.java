package com.dueflow.delay;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("delay_task_logs")
public class DelayTaskLog {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long taskId;
    private Integer attempt;
    private String status;
    private String error;
    private Long costMs;
    private String traceId;
    private LocalDateTime createdAt;
}
