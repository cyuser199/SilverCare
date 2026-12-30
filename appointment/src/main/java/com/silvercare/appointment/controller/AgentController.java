package com.silvercare.appointment.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.silvercare.appointment.common.ApiResponse;
import com.silvercare.appointment.dto.AgentInvokeRequest;
import com.silvercare.appointment.service.AgentToolService;

import jakarta.validation.Valid;

/** 面向智能体的预约接口：工具清单 + 按工具名调用。 */
@RestController
@RequestMapping("/api/v1/agent")
public class AgentController {

    private final AgentToolService agentToolService;

    public AgentController(AgentToolService agentToolService) {
        this.agentToolService = agentToolService;
    }

    /** 返回 OpenAI function calling 格式的工具清单。 */
    @GetMapping("/tools")
    public JsonNode tools() {
        return agentToolService.tools();
    }

    /** 按工具名调用预约能力（available / book / reschedule / cancel / querySlots / listHospitals / listDepartments / getAppointment）。 */
    @PostMapping("/invoke")
    public ApiResponse<Object> invoke(@Valid @RequestBody AgentInvokeRequest request) {
        return agentToolService.call(request);
    }
}
