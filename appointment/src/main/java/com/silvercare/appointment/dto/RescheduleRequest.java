package com.silvercare.appointment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 改期请求：仅支持调整到同一医院同一科室内的其他号源时段。
 *
 * @param newSlotId 新的号源时段编号
 * @param reason    改期原因（可选）
 */
public record RescheduleRequest(
        @NotBlank(message = "新号源编号 newSlotId 不能为空")
        String newSlotId,

        @Size(max = 200, message = "改期原因 reason 长度不能超过 200 个字符")
        String reason) {
}
