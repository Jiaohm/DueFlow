package com.dueflow.appointment;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("appointments")
public class Appointment {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long shopId;
    private LocalDateTime appointTime;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public enum Status {
        BOOKED, REMINDED, COMPLETED, CANCELED
    }
}
