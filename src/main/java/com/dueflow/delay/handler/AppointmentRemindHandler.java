package com.dueflow.delay.handler;

import com.dueflow.appointment.AppointmentMapper;
import com.dueflow.delay.DelayTask;
import com.dueflow.delay.TaskHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
@RequiredArgsConstructor
public class AppointmentRemindHandler implements TaskHandler {

    private final AppointmentMapper appointmentMapper;

    @Override
    public DelayTask.Type type() {
        return DelayTask.Type.APPOINTMENT_REMIND;
    }

    @Override
    @Transactional
    public void handle(DelayTask task) {
        Long appointmentId = Long.valueOf(task.getBizKey());
        int reminded = appointmentMapper.remindIfBooked(appointmentId);
        if (reminded == 1) {
            log.info("[MOCK NOTIFY] appointment {} reminder sent", appointmentId);
        } else {
            log.info("appointment {} not BOOKED, skip reminder", appointmentId);
        }
    }
}
