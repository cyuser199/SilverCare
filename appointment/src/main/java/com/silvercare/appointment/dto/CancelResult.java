package com.silvercare.appointment.dto;

/** 取消结果：包含预约单最新状态与已释放（余量恢复）的号源。 */
public record CancelResult(
        AppointmentView appointment,
        SlotView releasedSlot) {
}
