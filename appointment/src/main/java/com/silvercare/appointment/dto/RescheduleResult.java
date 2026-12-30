package com.silvercare.appointment.dto;

/** 改期结果：包含预约单最新状态、释放的原号源与占用后的新号源。 */
public record RescheduleResult(
        AppointmentView appointment,
        SlotView releasedSlot,
        SlotView newSlot) {
}
