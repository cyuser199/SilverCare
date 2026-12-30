package com.silvercare.appointment.dto;

import java.util.Map;

import jakarta.validation.constraints.NotBlank;

/**
 * 智能体按工具名调用预约能力的请求体。
 *
 * @param tool      工具名，见 {@code GET /api/v1/agent/tools}
 * @param arguments 工具参数对象
 */
public record AgentInvokeRequest(
        @NotBlank(message = "工具名 tool 不能为空")
        String tool,

        Map<String, Object> arguments) {

    public AgentInvokeRequest {
        if (arguments == null) {
            arguments = Map.of();
        }
    }
}
