package com.silvercare.appointment.dto;

import java.util.List;

/** 号源查询结果。指定日期无号时 {@code hasAvailable=false} 且 {@code alternatives} 给出可选日期与时段。 */
public record SlotQueryView(
        HospitalBrief hospital,
        DepartmentBrief department,
        String date,
        String weekday,
        String periodFilter,
        List<SlotView> slots,
        int totalSlots,
        int availableSlots,
        int totalRemaining,
        boolean hasAvailable,
        AlternativesView alternatives) {

    /** 医院简要信息。 */
    public record HospitalBrief(String hospitalId, String name, String level) {
    }

    /** 科室简要信息。 */
    public record DepartmentBrief(String departmentId, String name, String location) {
    }
}
