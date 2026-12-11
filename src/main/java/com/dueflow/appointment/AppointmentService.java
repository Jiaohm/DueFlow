package com.dueflow.appointment;

import com.dueflow.common.BizException;
import com.dueflow.config.DemoProperties;
import com.dueflow.delay.DelayTask;
import com.dueflow.delay.DelayTaskService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AppointmentService {

    private final AppointmentMapper appointmentMapper;
    private final DelayTaskService delayTaskService;
    private final DemoProperties properties;

    /**
     * 预约 + 埋提醒任务
     */
    @Transactional
    public Appointment book(Long userId, Long shopId, Long appointInSeconds) {
        LocalDateTime now = LocalDateTime.now();
        Appointment appointment = new Appointment();
        appointment.setUserId(userId);
        appointment.setShopId(shopId);
        appointment.setAppointTime(now.plusSeconds(appointInSeconds));
        appointment.setStatus(Appointment.Status.BOOKED.name());
        appointmentMapper.insert(appointment);

        LocalDateTime remindAt = appointment.getAppointTime().minus(properties.reminderAhead());
        if (remindAt.isBefore(now)) {
            remindAt = now;
        }
        delayTaskService.create(
                DelayTask.Type.APPOINTMENT_REMIND,
                appointment.getId().toString(),
                remindAt,
                Map.of("appointmentId", appointment.getId())
        );
        log.info("appointment {} booked at {}, remind at {}",
                appointment.getId(), appointment.getAppointTime(), remindAt);
        return appointment;
    }

    /**
     * 【修改为】W5-B：查询校验归属，避免看到别人的预约。
     */
    public Appointment get(Long userId, Long id) {
        Appointment appointment = appointmentMapper.selectById(id);
        if (appointment == null || !appointment.getUserId().equals(userId)) {
            throw new BizException("预约不存在");
        }
        return appointment;
    }
}
