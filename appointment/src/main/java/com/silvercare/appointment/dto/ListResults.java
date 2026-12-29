package com.silvercare.appointment.dto;

import java.time.LocalDate;
import java.util.List;

/** 列表类响应数据。 */
public final class ListResults {

    private ListResults() {
    }

    /** 医院列表。 */
    public record HospitalListResult(List<HospitalView> hospitals, int total, LocalDate businessDate) {
    }

    /** 科室列表。 */
    public record DepartmentListResult(SlotQueryView.HospitalBrief hospital, List<DepartmentView> departments, int total) {
    }

    /** 预约单列表。 */
    public record AppointmentListResult(List<AppointmentView> appointments, int total) {
    }

    /** 模拟数据重置结果。 */
    public record ResetResult(LocalDate businessDate, int slotCount, int appointmentCount) {
    }
}
