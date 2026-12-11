package com.dueflow.appointment;

import com.dueflow.auth.UserContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 【修改为】W5-B：userId 来自登录态，不再由请求体传入。
 */
@RestController
@RequestMapping("/api/appointments")
@RequiredArgsConstructor
public class AppointmentController {

    private final AppointmentService appointmentService;

    @PostMapping
    public Appointment book(@RequestBody @Valid BookAppointmentRequest request) {
        return appointmentService.book(UserContext.get(), request.shopId(), request.appointInSeconds());
    }

    @GetMapping("/{id}")
    public Appointment get(@PathVariable Long id) {
        return appointmentService.get(UserContext.get(), id);
    }

    public record BookAppointmentRequest(
            @NotNull Long shopId,
            @NotNull @Min(1) Long appointInSeconds
    ) {
    }
}
