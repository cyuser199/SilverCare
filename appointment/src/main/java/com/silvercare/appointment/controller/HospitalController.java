package com.silvercare.appointment.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.silvercare.appointment.common.ApiResponse;
import com.silvercare.appointment.dto.ListResults.DepartmentListResult;
import com.silvercare.appointment.dto.ListResults.HospitalListResult;
import com.silvercare.appointment.dto.ServiceResult;
import com.silvercare.appointment.service.SlotQueryService;

/** 医院与科室查询接口。 */
@RestController
@RequestMapping("/api/v1")
public class HospitalController {

    private final SlotQueryService slotQueryService;

    public HospitalController(SlotQueryService slotQueryService) {
        this.slotQueryService = slotQueryService;
    }

    /** 查询医院列表，可选同时返回各医院科室。 */
    @GetMapping("/hospitals")
    public ApiResponse<HospitalListResult> listHospitals(
            @RequestParam(defaultValue = "false") boolean includeDepartments) {
        ServiceResult<HospitalListResult> result = slotQueryService.listHospitals(includeDepartments);
        return ApiResponse.ok(result.message(), result.data());
    }

    /** 查询某医院下的科室列表（含各科室最近可预约日期）。 */
    @GetMapping("/hospitals/{hospitalId}/departments")
    public ApiResponse<DepartmentListResult> listDepartments(@PathVariable String hospitalId) {
        ServiceResult<DepartmentListResult> result = slotQueryService.listDepartments(hospitalId);
        return ApiResponse.ok(result.message(), result.data());
    }
}
