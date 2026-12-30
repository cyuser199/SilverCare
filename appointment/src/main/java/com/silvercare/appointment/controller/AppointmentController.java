package com.silvercare.appointment.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.silvercare.appointment.common.ApiResponse;
import com.silvercare.appointment.dto.AppointmentView;
import com.silvercare.appointment.dto.BookAppointmentRequest;
import com.silvercare.appointment.dto.BookResult;
import com.silvercare.appointment.dto.CancelRequest;
import com.silvercare.appointment.dto.CancelResult;
import com.silvercare.appointment.dto.ListResults.AppointmentListResult;
import com.silvercare.appointment.dto.RescheduleRequest;
import com.silvercare.appointment.dto.RescheduleResult;
import com.silvercare.appointment.dto.ServiceResult;
import com.silvercare.appointment.service.AppointmentService;

import jakarta.validation.Valid;

/** 预约、改期、取消与查询接口。 */
@RestController
@RequestMapping("/api/v1/appointments")
public class AppointmentController {

    private final AppointmentService appointmentService;

    public AppointmentController(AppointmentService appointmentService) {
        this.appointmentService = appointmentService;
    }

    /**
     * 提交预约。
     * <ul>
     *   <li>新预约成功返回 201；</li>
     *   <li>同一确认编号 confirmId 重复提交返回 200，{@code data.replayed=true}，不再扣减号源。</li>
     * </ul>
     */
    @PostMapping
    public ResponseEntity<ApiResponse<BookResult>> book(@Valid @RequestBody BookAppointmentRequest request) {
        ServiceResult<BookResult> result = appointmentService.book(request);
        HttpStatus status = result.data().replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(ApiResponse.ok(result.message(), result.data()));
    }

    /** 查询预约单列表（可按就诊人、状态过滤）。 */
    @GetMapping
    public ApiResponse<AppointmentListResult> list(@RequestParam(required = false) String userId,
                                                   @RequestParam(required = false) String status) {
        ServiceResult<AppointmentListResult> result = appointmentService.list(userId, status);
        return ApiResponse.ok(result.message(), result.data());
    }

    /** 按预约单号查询预约详情（含操作轨迹）。 */
    @GetMapping("/{appointmentNo}")
    public ApiResponse<AppointmentView> get(@PathVariable String appointmentNo) {
        ServiceResult<AppointmentView> result = appointmentService.get(appointmentNo);
        return ApiResponse.ok(result.message(), result.data());
    }

    /** 改期：调整到同一医院同一科室内的其他号源时段。 */
    @PostMapping("/{appointmentNo}/reschedule")
    public ApiResponse<RescheduleResult> reschedule(@PathVariable String appointmentNo,
                                                    @Valid @RequestBody RescheduleRequest request) {
        ServiceResult<RescheduleResult> result = appointmentService.reschedule(appointmentNo, request);
        return ApiResponse.ok(result.message(), result.data());
    }

    /** 取消预约：状态变为已取消，并立即恢复号源余量。 */
    @PostMapping("/{appointmentNo}/cancel")
    public ApiResponse<CancelResult> cancel(@PathVariable String appointmentNo,
                                            @RequestBody(required = false) CancelRequest request) {
        ServiceResult<CancelResult> result = appointmentService.cancel(appointmentNo, request);
        return ApiResponse.ok(result.message(), result.data());
    }
}
