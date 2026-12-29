package com.silvercare.appointment.dto;

import java.time.LocalDate;

/** 科室视图：附带该科室最近一个有号日期，便于直接引导用户选日期。 */
public record DepartmentView(
        String departmentId,
        String hospitalId,
        String name,
        String alias,
        String location,
        String description,
        LocalDate nextAvailableDate) {
}
