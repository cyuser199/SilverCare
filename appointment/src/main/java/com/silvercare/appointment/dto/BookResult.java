package com.silvercare.appointment.dto;

/**
 * 预约结果。
 *
 * @param replayed 是否为确认编号重复提交的幂等回放（true 表示本次未再次扣减号源）
 */
public record BookResult(
        AppointmentView appointment,
        SlotView slot,
        boolean replayed,
        String nextSteps) {
}
