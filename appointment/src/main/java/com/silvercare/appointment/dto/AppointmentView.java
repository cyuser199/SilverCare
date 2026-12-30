package com.silvercare.appointment.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;

/** 预约单视图（含操作轨迹）。手机号脱敏后输出，日志与接口均不暴露完整号码。 */
public record AppointmentView(
        String appointmentNo,
        String userId,
        String patientName,
        String phoneMasked,
        String hospitalId,
        String hospitalName,
        String departmentId,
        String departmentName,
        String location,
        String slotId,
        String date,
        String weekday,
        String period,
        @JsonFormat(pattern = "HH:mm") java.time.LocalTime startTime,
        @JsonFormat(pattern = "HH:mm") java.time.LocalTime endTime,
        String doctor,
        String status,
        String statusText,
        int rescheduleCount,
        String remark,
        String cancelReason,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") java.time.LocalDateTime cancelledAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") java.time.LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") java.time.LocalDateTime updatedAt,
        List<EventView> history) {

    /** 操作轨迹视图。 */
    public record EventView(
            String action,
            @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") java.time.LocalDateTime at,
            String detail,
            String fromSlotId,
            String toSlotId) {
    }
}
