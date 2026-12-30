package com.silvercare.appointment.dto;

import java.util.List;

/** 医院视图（可选携带科室列表）。 */
public record HospitalView(
        String hospitalId,
        String name,
        String alias,
        String level,
        String address,
        String phone,
        String intro,
        int departmentCount,
        List<DepartmentBrief> departments) {

    /** 医院下的科室简要信息。 */
    public record DepartmentBrief(String departmentId, String name, String location) {
    }
}
