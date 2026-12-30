package com.silvercare.appointment.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.silvercare.appointment.dto.SlotView;
import com.silvercare.appointment.support.ApiTestBase;

/**
 * 医院 / 科室 / 号源查询接口测试（需求 FR-01、FR-03）。
 */
class SlotQueryApiTest extends ApiTestBase {

    @Test
    @DisplayName("TC-01 查询医院列表（含科室）：返回 3 家模拟医院及科室信息")
    void queryHospitals_withDepartments() throws Exception {
        JsonResponse r = getJson("/api/v1/hospitals", "includeDepartments", "true");

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.success()).isTrue();
        assertThat(r.code()).isEqualTo("OK");
        JsonNode data = r.data();
        assertThat(data.path("total").asInt()).isEqualTo(3);
        assertThat(data.path("businessDate").asText()).isEqualTo(today.toString());
        JsonNode h001 = data.path("hospitals").get(0);
        assertThat(h001.path("hospitalId").asText()).isEqualTo("H001");
        assertThat(h001.path("name").asText()).isEqualTo("市第一人民医院");
        assertThat(h001.path("departmentCount").asInt()).isEqualTo(4);
        assertThat(h001.path("departments").size()).isEqualTo(4);
        assertThat(h001.path("departments").get(0).path("departmentId").asText()).isEqualTo("D001");
    }

    @Test
    @DisplayName("TC-02 查询医院科室列表：返回 4 个科室及最近可预约日期")
    void queryDepartments_returnsNextAvailableDate() throws Exception {
        JsonResponse r = getJson("/api/v1/hospitals/H001/departments");

        assertThat(r.status()).isEqualTo(200);
        JsonNode data = r.data();
        assertThat(data.path("hospital").path("hospitalId").asText()).isEqualTo("H001");
        assertThat(data.path("total").asInt()).isEqualTo(4);
        for (JsonNode dept : data.path("departments")) {
            assertThat(dept.path("nextAvailableDate").isNull()).isFalse();
        }
        JsonNode eye = data.path("departments").get(3);
        assertThat(eye.path("departmentId").asText()).isEqualTo("D004");
        assertThat(eye.path("name").asText()).isEqualTo("眼科");
        assertThat(eye.path("nextAvailableDate").asText()).isEqualTo(d(1));
    }

    @Test
    @DisplayName("TC-03 按医院、科室、日期查询可预约时段：返回各时段余量，已满时段标记 full")
    void querySlots_byHospitalDepartmentAndDate() throws Exception {
        JsonResponse r = getJson("/api/v1/slots", "hospitalId", "H001", "departmentId", "D001", "date", d(1));

        assertThat(r.status()).isEqualTo(200);
        JsonNode data = r.data();
        assertThat(data.path("date").asText()).isEqualTo(d(1));
        assertThat(data.path("department").path("name").asText()).isEqualTo("心血管内科");
        assertThat(data.path("hasAvailable").asBoolean()).isTrue();
        assertThat(data.path("totalSlots").asInt()).isEqualTo(3);
        assertThat(data.path("availableSlots").asInt()).isEqualTo(2);
        assertThat(data.path("totalRemaining").asInt()).isEqualTo(8);
        assertThat(data.path("slots").size()).isEqualTo(3);
        assertThat(data.path("alternatives").isNull()).isTrue();

        JsonNode first = data.path("slots").get(0);
        assertThat(first.path("slotId").asText()).isEqualTo(slot("D001", 1, null, "available", 0).slotId());
        assertThat(first.path("period").asText()).isEqualTo("上午");
        assertThat(first.path("startTime").asText()).isEqualTo("08:30");
        assertThat(first.path("endTime").asText()).isEqualTo("09:30");
        assertThat(first.path("remaining").asInt()).isEqualTo(4);
        assertThat(first.path("status").asText()).isEqualTo("available");
        assertThat(data.path("slots").get(1).path("status").asText()).isEqualTo("full");
        assertThat(data.path("slots").get(1).path("remaining").asInt()).isZero();
        assertThat(r.message()).contains("可预约");
    }

    @Test
    @DisplayName("TC-04 按时段筛选且仅返回有余量时段：只返回下午可约时段")
    void querySlots_periodFilterAndOnlyAvailable() throws Exception {
        JsonResponse r = getJson("/api/v1/slots", "hospitalId", "H001", "departmentId", "D001", "date", d(1),
                "period", "下午", "onlyAvailable", "true");

        assertThat(r.status()).isEqualTo(200);
        JsonNode data = r.data();
        assertThat(data.path("periodFilter").asText()).isEqualTo("下午");
        assertThat(data.path("slots").size()).isEqualTo(1);
        JsonNode only = data.path("slots").get(0);
        assertThat(only.path("period").asText()).isEqualTo("下午");
        assertThat(only.path("startTime").asText()).isEqualTo("14:00");
        assertThat(only.path("doctor").asText()).contains("李慧");
        assertThat(only.path("status").asText()).isEqualTo("available");
    }

    @Test
    @DisplayName("TC-05 指定日期无号：返回可选日期与时段（向后 7 天优先）")
    void querySlots_fullDate_returnsAlternativeDatesAndSlots() throws Exception {
        JsonResponse r = getJson("/api/v1/slots", "hospitalId", "H001", "departmentId", "D001", "date", d(3));

        assertThat(r.status()).isEqualTo(200);
        JsonNode data = r.data();
        assertThat(data.path("hasAvailable").asBoolean()).isFalse();
        assertThat(data.path("availableSlots").asInt()).isZero();
        assertThat(data.path("slots").size()).isEqualTo(2);
        for (JsonNode s : data.path("slots")) {
            assertThat(s.path("status").asText()).isEqualTo("full");
        }
        JsonNode alternatives = data.path("alternatives");
        assertThat(alternatives.path("searchMode").asText()).isEqualTo("forward_7_days");
        assertThat(alternatives.path("summary").asText()).contains(d(4));
        JsonNode otherDates = alternatives.path("otherDates");
        assertThat(otherDates.size()).isGreaterThanOrEqualTo(2);
        assertThat(otherDates.get(0).path("date").asText()).isEqualTo(d(4));
        assertThat(otherDates.get(0).path("slotCount").asInt()).isEqualTo(2);
        assertThat(otherDates.get(0).path("slots").get(0).path("remaining").asInt()).isPositive();
        assertThat(r.message()).contains(d(4));
    }

    @Test
    @DisplayName("TC-06 无排班日期查询：当天无时段，回退为可预约窗口内其余有号日期")
    void querySlots_noScheduleDate_fallsBackToWindowDates() throws Exception {
        JsonResponse r = getJson("/api/v1/slots", "hospitalId", "H001", "departmentId", "D001", "date", d(6));

        assertThat(r.status()).isEqualTo(200);
        JsonNode data = r.data();
        assertThat(data.path("totalSlots").asInt()).isZero();
        assertThat(data.path("slots").size()).isZero();
        assertThat(data.path("hasAvailable").asBoolean()).isFalse();
        assertThat(r.message()).contains("没有排班");
        JsonNode alternatives = data.path("alternatives");
        assertThat(alternatives.path("searchMode").asText()).isEqualTo("window_fallback");
        JsonNode otherDates = alternatives.path("otherDates");
        assertThat(otherDates.size()).isEqualTo(4);
        assertThat(otherDates.get(0).path("date").asText()).isEqualTo(d(1));
        assertThat(otherDates.get(1).path("date").asText()).isEqualTo(d(2));
        assertThat(otherDates.get(2).path("date").asText()).isEqualTo(d(4));
    }

    @Test
    @DisplayName("TC-07 查询日期超出可预约窗口：返回 400 DATE_OUT_OF_RANGE 及窗口范围")
    void querySlots_dateBeyondWindow_rejected() throws Exception {
        JsonResponse r = getJson("/api/v1/slots", "hospitalId", "H001", "departmentId", "D001", "date", d(30));

        assertThat(r.status()).isEqualTo(400);
        assertThat(r.success()).isFalse();
        assertThat(r.code()).isEqualTo("DATE_OUT_OF_RANGE");
        assertThat(r.message()).contains("14 天");
        assertThat(r.data().path("maxDate").asText()).isEqualTo(d(13));
        assertThat(r.data().path("today").asText()).isEqualTo(today.toString());
    }

    @Test
    @DisplayName("TC-08 查询日期早于今天：返回 400 DATE_OUT_OF_RANGE")
    void querySlots_pastDate_rejected() throws Exception {
        JsonResponse r = getJson("/api/v1/slots", "hospitalId", "H001", "departmentId", "D001", "date", d(-1));

        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("DATE_OUT_OF_RANGE");
        assertThat(r.message()).contains("早于今天");
    }

    @Test
    @DisplayName("TC-09 查询不存在的医院：返回 404 HOSPITAL_NOT_FOUND 及可选医院")
    void querySlots_unknownHospital_rejected() throws Exception {
        JsonResponse r = getJson("/api/v1/slots", "hospitalId", "H999", "departmentId", "D001", "date", d(1));

        assertThat(r.status()).isEqualTo(404);
        assertThat(r.code()).isEqualTo("HOSPITAL_NOT_FOUND");
        assertThat(r.message()).contains("未找到医院");
        assertThat(r.data().path("availableHospitals").size()).isEqualTo(3);
    }

    @Test
    @DisplayName("TC-10 科室不属于所选医院：返回 400 DEPARTMENT_HOSPITAL_MISMATCH")
    void querySlots_departmentNotInHospital_rejected() throws Exception {
        JsonResponse r = getJson("/api/v1/slots", "hospitalId", "H002", "departmentId", "D001", "date", d(1));

        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("DEPARTMENT_HOSPITAL_MISMATCH");
        assertThat(r.message()).contains("不属于");
    }

    @Test
    @DisplayName("TC-11 查询单个号源详情：返回实时余量与就诊地点")
    void getSlot_returnsRealTimeRemaining() throws Exception {
        SlotView s = availableSlot("D001", 1, 0);
        JsonResponse r = getJson("/api/v1/slots/" + s.slotId());

        assertThat(r.status()).isEqualTo(200);
        JsonNode data = r.data();
        assertThat(data.path("slotId").asText()).isEqualTo(s.slotId());
        assertThat(data.path("remaining").asInt()).isEqualTo(4);
        assertThat(data.path("capacity").asInt()).isEqualTo(6);
        assertThat(data.path("booked").asInt()).isEqualTo(2);
        assertThat(data.path("hospitalName").asText()).isEqualTo("市第一人民医院");
        assertThat(data.path("departmentName").asText()).isEqualTo("心血管内科");
        assertThat(data.path("location").asText()).isEqualTo("门诊楼3层 302诊室");
    }
}
