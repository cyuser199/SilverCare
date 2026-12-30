package com.silvercare.appointment.dto;

import jakarta.validation.constraints.Size;

/** 取消请求。 */
public record CancelRequest(
        @Size(max = 200, message = "取消原因 reason 长度不能超过 200 个字符")
        String reason) {
}
