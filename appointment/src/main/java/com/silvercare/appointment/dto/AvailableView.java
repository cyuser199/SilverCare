package com.silvercare.appointment.dto;

import java.util.List;

/**
 * 智能体工具 {@code available(plan)} 的返回数据。
 *
 * <p>{@code available=false} 属于正常查询结果（HTTP 200、success=true），
 * 由 {@code reasonCode} 区分原因：{@code SLOT_FULL}（当天有时段但已约满 / 所查时段已满）、
 * {@code NO_SLOT_FOR_DATE}（当天该科室没有排班），并在 {@code alternatives} 中给出可选日期与时段。
 */
public record AvailableView(
        boolean available,
        String reasonCode,
        ResolvedPlan resolved,
        List<SlotView> slots,
        String recommendedSlotId,
        AlternativesView alternatives) {

    /** 解析后的医院 / 科室 / 日期。 */
    public record ResolvedPlan(
            String hospitalId,
            String hospitalName,
            String departmentId,
            String departmentName,
            String location,
            String date,
            String weekday,
            String periodFilter) {
    }
}
