package com.silvercare.appointment.dto;

import java.time.LocalDate;

/** 健康检查 / 运行概况。 */
public record HealthView(
        String status,
        LocalDate businessDate,
        int hospitalCount,
        int departmentCount,
        int slotCount,
        int appointmentCount,
        int activeAppointmentCount) {
}
