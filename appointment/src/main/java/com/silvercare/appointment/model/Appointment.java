package com.silvercare.appointment.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 预约单。{@code hospitalName} / {@code departmentName} 为查询时联表得到的展示字段，不落库。
 *
 * <p>{@code confirmId} 为智能体核对计划后下发的确认编号，用于重复提交去重（唯一约束）。
 */
public record Appointment(
        Long id,
        String appointmentNo,
        String userId,
        String patientName,
        String phone,
        String hospitalId,
        String hospitalName,
        String departmentId,
        String departmentName,
        String slotId,
        LocalDate appointmentDate,
        Period period,
        LocalTime startTime,
        LocalTime endTime,
        String doctor,
        String location,
        AppointmentStatus status,
        String confirmId,
        int rescheduleCount,
        String remark,
        String cancelReason,
        LocalDateTime cancelledAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
