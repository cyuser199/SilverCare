package com.silvercare.appointment.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.silvercare.appointment.common.ApiResponse;
import com.silvercare.appointment.dto.ServiceResult;
import com.silvercare.appointment.dto.SlotQueryView;
import com.silvercare.appointment.dto.SlotView;
import com.silvercare.appointment.service.SlotQueryService;

/** 号源时段查询接口。 */
@RestController
@RequestMapping("/api/v1")
public class SlotController {

    private final SlotQueryService slotQueryService;

    public SlotController(SlotQueryService slotQueryService) {
        this.slotQueryService = slotQueryService;
    }

    /**
     * 按医院、科室、日期查询号源时段；指定日期无号时返回可选日期与时段（alternatives）。
     *
     * @param period        可选：上午 / 下午
     * @param onlyAvailable 是否只返回仍有余量的时段，默认 false
     */
    @GetMapping("/slots")
    public ApiResponse<SlotQueryView> querySlots(
            @RequestParam String hospitalId,
            @RequestParam String departmentId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) String period,
            @RequestParam(defaultValue = "false") boolean onlyAvailable) {
        ServiceResult<SlotQueryView> result = slotQueryService.querySlots(hospitalId, departmentId, date, period,
                onlyAvailable);
        return ApiResponse.ok(result.message(), result.data());
    }

    /** 查询单个号源时段详情（含实时余量）。 */
    @GetMapping("/slots/{slotId}")
    public ApiResponse<SlotView> getSlot(@PathVariable String slotId) {
        ServiceResult<SlotView> result = slotQueryService.getSlot(slotId);
        return ApiResponse.ok(result.message(), result.data());
    }
}
