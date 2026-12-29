package com.silvercare.appointment.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.silvercare.appointment.dto.SlotView;
import com.silvercare.appointment.support.ApiTestBase;

/**
 * 面向智能体的预约接口测试（需求 FR-04）：验证 available(plan)、book、取消后号源恢复、
 * 无号返回可选日期时段、重复提交（确认编号去重）、未知工具与缺参等场景。
 */
class AgentToolApiTest extends ApiTestBase {

    @Test
    @DisplayName("TC-36 获取智能体工具清单：包含 8 个工具及参数定义")
    void agentTools_manifestContainsRequiredTools() throws Exception {
        JsonResponse r = getJson("/api/v1/agent/tools");

        assertThat(r.status()).isEqualTo(200);
        JsonNode manifest = r.body();
        assertThat(manifest.path("module").asText()).isEqualTo("appointment");
        JsonNode tools = manifest.path("tools");
        assertThat(tools.size()).isEqualTo(8);
        List<String> names = new java.util.ArrayList<>();
        for (JsonNode t : tools) {
            names.add(t.path("function").path("name").asText());
        }
        assertThat(names).containsExactly("available", "book", "reschedule", "cancel", "querySlots", "listHospitals",
                "listDepartments", "getAppointment");
        JsonNode availableTool = tools.get(0).path("function");
        assertThat(availableTool.path("parameters").path("required").get(0).asText()).isEqualTo("plan");
        assertThat(availableTool.path("parameters").path("properties").path("plan").path("properties")
                .has("hospital")).isTrue();
        JsonNode bookTool = tools.get(1).path("function");
        assertThat(bookTool.path("parameters").path("required").toString()).contains("confirmId").contains("plan");
    }

    @Test
    @DisplayName("TC-37 智能体调用 available(plan)：按口语别名“市一医院/眼科”解析并推荐最早可约时段")
    void agentAvailable_aliasPlan_returnsRecommendedSlot() throws Exception {
        SlotView expected = availableSlot("D004", 1, 0);
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("plan", plan("市一医院", "眼科", d(1)));

        JsonResponse r = invokeAgent("available", args);

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.success()).isTrue();
        assertThat(r.code()).isEqualTo("OK");
        JsonNode data = r.data();
        assertThat(data.path("available").asBoolean()).isTrue();
        assertThat(data.path("reasonCode").isNull()).isTrue();
        assertThat(data.path("resolved").path("hospitalId").asText()).isEqualTo("H001");
        assertThat(data.path("resolved").path("hospitalName").asText()).isEqualTo("市第一人民医院");
        assertThat(data.path("resolved").path("departmentId").asText()).isEqualTo("D004");
        assertThat(data.path("resolved").path("departmentName").asText()).isEqualTo("眼科");
        assertThat(data.path("recommendedSlotId").asText()).isEqualTo(expected.slotId());
        assertThat(data.path("alternatives").isNull()).isTrue();
        assertThat(data.path("slots").size()).isEqualTo(2);
        assertThat(r.message()).contains("可预约时段").contains("推荐");
    }

    @Test
    @DisplayName("TC-38 智能体调用 available(plan) 指定时段已满：available=false、reasonCode=SLOT_FULL 并给出备选")
    void agentAvailable_fullPeriod_returnsAlternatives() throws Exception {
        Map<String, Object> p = plan("市一医院", "眼科", d(2));
        p.put("period", "上午");
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("plan", p);

        JsonResponse r = invokeAgent("available", args);

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.success()).isTrue();
        JsonNode data = r.data();
        assertThat(data.path("available").asBoolean()).isFalse();
        assertThat(data.path("reasonCode").asText()).isEqualTo("SLOT_FULL");
        assertThat(data.path("recommendedSlotId").isNull()).isTrue();
        assertThat(data.path("resolved").path("periodFilter").asText()).isEqualTo("上午");
        assertThat(data.path("slots").size()).isEqualTo(1);
        assertThat(data.path("slots").get(0).path("status").asText()).isEqualTo("full");
        JsonNode alternatives = data.path("alternatives");
        assertThat(alternatives.path("sameDateSlots").size()).isPositive();
        assertThat(alternatives.path("otherDates").size()).isPositive();
        assertThat(alternatives.path("otherDates").get(0).path("slots").get(0).path("remaining").asInt()).isPositive();
        assertThat(r.message()).contains("没有可预约时段");
    }

    @Test
    @DisplayName("TC-39 智能体调用 available(plan) 当天无排班：reasonCode=NO_SLOT_FOR_DATE，回退窗口内备选日期")
    void agentAvailable_noSchedule_returnsNoSlotForDate() throws Exception {
        Map<String, Object> args = new LinkedHashMap<>();
        // 心血管内科在 today+6 无排班，且之后到窗口结束都无排班
        args.put("plan", plan("市第一人民医院", "心血管内科", d(6)));

        JsonResponse r = invokeAgent("available", args);

        assertThat(r.status()).isEqualTo(200);
        JsonNode data = r.data();
        assertThat(data.path("available").asBoolean()).isFalse();
        assertThat(data.path("reasonCode").asText()).isEqualTo("NO_SLOT_FOR_DATE");
        assertThat(data.path("slots").size()).isZero();
        assertThat(data.path("alternatives").path("searchMode").asText()).isEqualTo("window_fallback");
        assertThat(data.path("alternatives").path("otherDates").size()).isPositive();
    }

    @Test
    @DisplayName("TC-40 智能体调用 book：按计划自动选时段，预约成功并扣减号源余量")
    void agentBook_success_deductsSlot() throws Exception {
        SlotView target = availableSlot("D004", 1, 0);
        int before = remaining(target.slotId());
        Map<String, Object> args = bookArgs(plan("市一医院", "眼科", d(1)), "CONF-TC40", "P20260007", "孙爷爷",
                "13600000007");

        JsonResponse r = invokeAgent("book", args);

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.success()).isTrue();
        assertThat(r.message()).contains("预约成功");
        JsonNode data = r.data();
        assertThat(data.path("replayed").asBoolean()).isFalse();
        assertThat(data.path("appointment").path("appointmentNo").asText()).startsWith("APT-");
        assertThat(data.path("appointment").path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(data.path("appointment").path("departmentName").asText()).isEqualTo("眼科");
        assertThat(data.path("appointment").path("slotId").asText()).isEqualTo(target.slotId());
        assertThat(data.path("slot").path("remaining").asInt()).isEqualTo(before - 1);
        assertThat(remaining(target.slotId())).isEqualTo(before - 1);
    }

    @Test
    @DisplayName("TC-41 智能体重复提交同一确认编号：仅生成一张预约单，第二次 replayed=true 且余量不变")
    void agentBook_duplicateConfirmId_replaysOnce() throws Exception {
        SlotView target = availableSlot("D004", 1, 0);
        Map<String, Object> args = bookArgs(plan("市一医院", "眼科", d(1)), "CONF-TC41", "P20260007", "孙爷爷",
                "13600000007");

        JsonResponse first = invokeAgent("book", args);
        int afterFirst = remaining(target.slotId());
        JsonResponse second = invokeAgent("book", args);

        assertThat(first.status()).isEqualTo(200);
        assertThat(first.data().path("replayed").asBoolean()).isFalse();
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.success()).isTrue();
        assertThat(second.data().path("replayed").asBoolean()).isTrue();
        assertThat(second.data().path("appointment").path("appointmentNo").asText())
                .isEqualTo(first.data().path("appointment").path("appointmentNo").asText());
        assertThat(second.message()).contains("未重复扣减号源");
        assertThat(remaining(target.slotId())).isEqualTo(afterFirst).isEqualTo(3);
        assertThat(getJson("/api/v1/appointments", "userId", "P20260007").data().path("total").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("TC-42 智能体预约无号时段：返回 409 SLOT_FULL 与可选日期时段")
    void agentBook_noSlot_failsWithAlternatives() throws Exception {
        Map<String, Object> p = plan("市一医院", "眼科", d(2));
        p.put("period", "上午");
        int before = remaining(availableSlot("D004", 2, "下午", 0).slotId());

        JsonResponse r = invokeAgent("book", bookArgs(p, "CONF-TC42", "P20260008", "钱奶奶", "13200000008"));

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.success()).isFalse();
        assertThat(r.code()).isEqualTo("SLOT_FULL");
        assertThat(r.message()).contains("没有可预约时段").contains("请换个日期");
        assertThat(r.data().path("alternatives").path("otherDates").size()).isPositive();
        assertThat(r.data().path("alternatives").path("sameDateSlots").size()).isPositive();
        assertThat(remaining(availableSlot("D004", 2, "下午", 0).slotId())).isEqualTo(before);
    }

    @Test
    @DisplayName("TC-43 智能体调用 cancel：取消成功，号源余量恢复且可再次预约")
    void agentCancel_restoresSlot() throws Exception {
        SlotView target = availableSlot("D004", 1, 0);
        int initial = remaining(target.slotId());
        JsonResponse booked = invokeAgent("book",
                bookArgs(plan("市一医院", "眼科", d(1)), "CONF-TC43", "P20260009", "吴爷爷", "13100000009"));
        assertThat(booked.status()).isEqualTo(200);
        assertThat(booked.success()).isTrue();
        String no = booked.data().path("appointment").path("appointmentNo").asText();
        assertThat(remaining(target.slotId())).isEqualTo(initial - 1);

        Map<String, Object> cancelArgs = new LinkedHashMap<>();
        cancelArgs.put("appointmentNo", no);
        cancelArgs.put("reason", "用户决定改天再约");
        JsonResponse cancelled = invokeAgent("cancel", cancelArgs);

        assertThat(cancelled.status()).isEqualTo(200);
        assertThat(cancelled.success()).isTrue();
        assertThat(cancelled.data().path("appointment").path("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.data().path("releasedSlot").path("remaining").asInt()).isEqualTo(initial);
        assertThat(remaining(target.slotId())).isEqualTo(initial);

        Map<String, Object> availableArgs = new LinkedHashMap<>();
        availableArgs.put("plan", plan("市一医院", "眼科", d(1)));
        JsonResponse availableAgain = invokeAgent("available", availableArgs);
        assertThat(availableAgain.data().path("available").asBoolean()).isTrue();
        assertThat(availableAgain.data().path("recommendedSlotId").asText()).isEqualTo(target.slotId());
    }

    @Test
    @DisplayName("TC-44 智能体调用不存在的工具：返回 400 TOOL_NOT_FOUND 及可用工具列表")
    void agentInvoke_unknownTool_rejected() throws Exception {
        JsonResponse r = invokeAgent("flyToMoon", Map.of());

        assertThat(r.status()).isEqualTo(400);
        assertThat(r.success()).isFalse();
        assertThat(r.code()).isEqualTo("TOOL_NOT_FOUND");
        assertThat(r.message()).contains("未知工具");
        assertThat(r.data().path("availableTools").size()).isEqualTo(8);
    }

    @Test
    @DisplayName("TC-45 智能体调用 book 缺少确认编号：返回 400 VALIDATION_ERROR")
    void agentBook_missingConfirmId_rejected() throws Exception {
        Map<String, Object> args = bookArgs(plan("市一医院", "眼科", d(1)), null, "P20260010", "郑奶奶", "13000000010");

        JsonResponse r = invokeAgent("book", args);

        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("VALIDATION_ERROR");
        assertThat(r.message()).contains("confirmId");
        assertThat(remaining(availableSlot("D004", 1, 0).slotId())).isEqualTo(4);
    }

    @Test
    @DisplayName("TC-46 智能体按医院/科室别名解析：市中医院 + 针灸科 → H002 / D006")
    void agentAvailable_hospitalDepartmentAliasResolved() throws Exception {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("plan", plan("市中医院", "针灸科", d(2)));

        JsonResponse r = invokeAgent("available", args);

        assertThat(r.status()).isEqualTo(200);
        JsonNode data = r.data();
        assertThat(data.path("available").asBoolean()).isTrue();
        assertThat(data.path("resolved").path("hospitalId").asText()).isEqualTo("H002");
        assertThat(data.path("resolved").path("hospitalName").asText()).isEqualTo("市中医院");
        assertThat(data.path("resolved").path("departmentId").asText()).isEqualTo("D006");
        assertThat(data.path("resolved").path("departmentName").asText()).isEqualTo("针灸推拿科");
        assertThat(data.path("recommendedSlotId").asText()).isEqualTo(availableSlot("D006", 2, 0).slotId());
    }

    // ------------------------------------------------------------------ 辅助
    private Map<String, Object> bookArgs(Map<String, Object> plan, String confirmId, String userId,
                                         String patientName, String phone) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("plan", plan);
        if (confirmId != null) {
            args.put("confirmId", confirmId);
        }
        args.put("userId", userId);
        args.put("patientName", patientName);
        args.put("phone", phone);
        return args;
    }
}
