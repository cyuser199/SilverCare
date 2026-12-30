package com.silvercare.appointment.controller;

import java.time.LocalDate;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.silvercare.appointment.common.ApiResponse;
import com.silvercare.appointment.dto.HealthView;
import com.silvercare.appointment.dto.ListResults.ResetResult;
import com.silvercare.appointment.dto.ResetRequest;
import com.silvercare.appointment.dto.ServiceResult;
import com.silvercare.appointment.service.AppointmentService;
import com.silvercare.appointment.service.MockDataService;

/** 健康检查与模拟数据重置（演示 / 测试用）。 */
@RestController
@RequestMapping("/api/v1")
public class AdminController {

    private final AppointmentService appointmentService;
    private final MockDataService mockDataService;

    public AdminController(AppointmentService appointmentService, MockDataService mockDataService) {
        this.appointmentService = appointmentService;
        this.mockDataService = mockDataService;
    }

    /** 健康检查 + 运行概况。 */
    @GetMapping("/health")
    public ApiResponse<HealthView> health() {
        ServiceResult<HealthView> result = appointmentService.health();
        return ApiResponse.ok(result.message(), result.data());
    }

    /** 重置模拟数据：清空预约单并按基准日期（默认当天）重新物化号源。 */
    @PostMapping("/admin/reset")
    public ApiResponse<ResetResult> reset(@RequestBody(required = false) ResetRequest request) {
        LocalDate date = request == null ? null : request.date();
        ServiceResult<ResetResult> result = mockDataService.reset(date);
        return ApiResponse.ok(result.message(), result.data());
    }
}
