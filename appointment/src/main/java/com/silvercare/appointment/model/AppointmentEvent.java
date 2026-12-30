package com.silvercare.appointment.model;

import java.time.LocalDateTime;

/**
 * 预约单操作轨迹（预约 / 改期 / 取消），用于追溯与对账。
 */
public record AppointmentEvent(
        Long id,
        Long appointmentId,
        String action,
        String fromSlotId,
        String toSlotId,
        String detail,
        LocalDateTime createdAt) {
}
