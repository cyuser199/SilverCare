package com.silvercare.appointment.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.silvercare.appointment.dto.SlotQueryView;
import com.silvercare.appointment.dto.SlotView;
import com.silvercare.appointment.service.AppointmentService;
import com.silvercare.appointment.service.MockDataService;
import com.silvercare.appointment.service.SlotQueryService;

/**
 * 接口测试基类：每个用例前按“今天”重置模拟数据，提供号源定位与 JSON 断言辅助。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class ApiTestBase {

    @Autowired
    protected MockMvc mockMvc;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected MockDataService mockDataService;
    @Autowired
    protected AppointmentService appointmentService;
    @Autowired
    protected SlotQueryService slotQueryService;
    @Autowired
    protected Clock clock;

    /** 业务“今天”（北京时间） */
    protected LocalDate today;

    @BeforeEach
    void resetMockData() {
        today = LocalDate.now(clock);
        mockDataService.reset(today);
    }

    // ------------------------------------------------------------------ HTTP 辅助
    protected record JsonResponse(int status, JsonNode body) {
        public boolean success() {
            return body.path("success").asBoolean();
        }

        public String code() {
            return body.path("code").asText();
        }

        public String message() {
            return body.path("message").asText();
        }

        public JsonNode data() {
            return body.path("data");
        }
    }

    protected JsonResponse getJson(String url, Object... params) throws Exception {
        MockHttpServletRequestBuilder rb = get(url);
        for (int i = 0; i + 1 < params.length; i += 2) {
            rb.param(String.valueOf(params[i]), String.valueOf(params[i + 1]));
        }
        return perform(rb);
    }

    protected JsonResponse postJson(String url, Object body) throws Exception {
        MockHttpServletRequestBuilder rb = post(url).contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            rb.content(objectMapper.writeValueAsBytes(body));
        }
        return perform(rb);
    }

    private JsonResponse perform(MockHttpServletRequestBuilder rb) throws Exception {
        MvcResult result = mockMvc.perform(rb).andReturn();
        String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        return new JsonResponse(result.getResponse().getStatus(), objectMapper.readTree(content));
    }

    // ------------------------------------------------------------------ 数据辅助
    protected LocalDate day(int offset) {
        return today.plusDays(offset);
    }

    protected String d(int offset) {
        return day(offset).toString();
    }

    protected String hospitalOf(String departmentId) {
        return switch (departmentId) {
            case "D001", "D002", "D003", "D004" -> "H001";
            case "D005", "D006" -> "H002";
            case "D007" -> "H003";
            default -> throw new IllegalArgumentException("未知科室：" + departmentId);
        };
    }

    /**
     * 在某科室、某天（today+offset）、某时段（可空）中，按状态（available / full / closed）取第 nth 个号源。
     */
    protected SlotView slot(String departmentId, int offset, String period, String status, int nth) {
        String hospitalId = hospitalOf(departmentId);
        SlotQueryView view = slotQueryService.querySlots(hospitalId, departmentId, day(offset), period, false).data();
        List<SlotView> matched = view.slots().stream().filter(s -> s.status().equals(status)).toList();
        if (matched.size() <= nth) {
            throw new IllegalStateException("未找到第 " + nth + " 个状态为 " + status + " 的号源：" + departmentId
                    + " offset=" + offset + " period=" + period + "，实际 " + matched.size() + " 个");
        }
        return matched.get(nth);
    }

    protected SlotView availableSlot(String departmentId, int offset, int nth) {
        return slot(departmentId, offset, null, "available", nth);
    }

    protected SlotView availableSlot(String departmentId, int offset, String period, int nth) {
        return slot(departmentId, offset, period, "available", nth);
    }

    protected int remaining(String slotId) {
        return slotQueryService.getSlot(slotId).data().remaining();
    }

    protected Map<String, Object> bookBody(String userId, String patientName, String phone, String hospitalId,
                                           String departmentId, String slotId, String confirmId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId);
        body.put("patientName", patientName);
        body.put("phone", phone);
        body.put("hospitalId", hospitalId);
        body.put("departmentId", departmentId);
        body.put("slotId", slotId);
        if (confirmId != null) {
            body.put("confirmId", confirmId);
        }
        return body;
    }

    /** 直接通过 REST 预约成功并返回预约单号（断言 201）。 */
    protected String bookOk(String userId, String patientName, String phone, String departmentId, int offset,
                            int nth, String confirmId) throws Exception {
        SlotView s = availableSlot(departmentId, offset, nth);
        JsonResponse r = postJson("/api/v1/appointments",
                bookBody(userId, patientName, phone, hospitalOf(departmentId), departmentId, s.slotId(), confirmId));
        if (r.status() != 201) {
            throw new IllegalStateException("预约未成功：" + r.status() + " " + r.body());
        }
        return r.data().path("appointment").path("appointmentNo").asText();
    }

    protected Map<String, Object> plan(String hospital, String department, String date) {
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("hospital", hospital);
        plan.put("department", department);
        plan.put("date", date);
        return plan;
    }

    protected JsonResponse invokeAgent(String tool, Map<String, Object> arguments) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tool", tool);
        body.put("arguments", arguments);
        return postJson("/api/v1/agent/invoke", body);
    }
}
