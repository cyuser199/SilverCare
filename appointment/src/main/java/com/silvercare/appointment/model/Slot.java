package com.silvercare.appointment.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 号源时段：{@code capacity} 为总号源数，{@code booked} 为已约数，剩余号源 = capacity - booked。
 */
public record Slot(
        String id,
        String hospitalId,
        String departmentId,
        LocalDate slotDate,
        Period period,
        LocalTime startTime,
        LocalTime endTime,
        String doctor,
        int capacity,
        int booked,
        SlotStatus status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    /** 剩余号源（不会为负）。 */
    public int remaining() {
        return Math.max(capacity - booked, 0);
    }

    /** 是否可预约：正常放号且仍有余量。 */
    public boolean available() {
        return status == SlotStatus.OPEN && remaining() > 0;
    }

    /** 可约状态：available（可约）/ full（已满）/ closed（停诊）。 */
    public String availability() {
        if (status == SlotStatus.CLOSED) {
            return "closed";
        }
        return remaining() > 0 ? "available" : "full";
    }
}
