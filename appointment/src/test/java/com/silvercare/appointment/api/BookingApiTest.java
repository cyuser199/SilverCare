package com.silvercare.appointment.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.silvercare.appointment.dto.SlotView;
import com.silvercare.appointment.support.ApiTestBase;

/**
 * 预约接口测试（需求 FR-02、FR-03、NFR-02）。
 */
class BookingApiTest extends ApiTestBase {

    @Test
    @DisplayName("TC-12 预约成功：返回 201、预约单状态已预约，号源余量减少 1")
    void bookSuccess_deductsRemainingAndCreatesAppointment() throws Exception {
        SlotView target = availableSlot("D001", 1, 0);
        int before = remaining(target.slotId());

        JsonResponse r = postJson("/api/v1/appointments", bookBody("P20260001", "张桂芳", "13800000001",
                "H001", "D001", target.slotId(), "CONF-TC12"));

        assertThat(r.status()).isEqualTo(201);
        assertThat(r.success()).isTrue();
        assertThat(r.code()).isEqualTo("OK");
        assertThat(r.message()).contains("预约成功");

        JsonNode data = r.data();
        assertThat(data.path("replayed").asBoolean()).isFalse();
        JsonNode appointment = data.path("appointment");
        assertThat(appointment.path("appointmentNo").asText()).startsWith("APT-").endsWith("-0001");
        assertThat(appointment.path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(appointment.path("statusText").asText()).isEqualTo("已预约");
        assertThat(appointment.path("patientName").asText()).isEqualTo("张桂芳");
        assertThat(appointment.path("phoneMasked").asText()).isEqualTo("138****0001");
        assertThat(appointment.path("hospitalName").asText()).isEqualTo("市第一人民医院");
        assertThat(appointment.path("departmentName").asText()).isEqualTo("心血管内科");
        assertThat(appointment.path("date").asText()).isEqualTo(d(1));
        assertThat(appointment.path("period").asText()).isEqualTo("上午");
        assertThat(appointment.path("startTime").asText()).isEqualTo("08:30");
        assertThat(appointment.path("endTime").asText()).isEqualTo("09:30");
        assertThat(appointment.path("doctor").asText()).isEqualTo("王建国 主任医师");
        assertThat(appointment.path("location").asText()).isEqualTo("门诊楼3层 302诊室");
        assertThat(appointment.path("history").size()).isEqualTo(1);
        assertThat(appointment.path("history").get(0).path("action").asText()).isEqualTo("BOOK");
        assertThat(data.path("slot").path("remaining").asInt()).isEqualTo(before - 1);
        assertThat(data.path("nextSteps").asText()).contains("身份证");
        assertThat(remaining(target.slotId())).isEqualTo(before - 1);
    }

    @Test
    @DisplayName("TC-13 查询预约详情：返回预约单信息与操作轨迹")
    void getAppointment_returnsDetailWithHistory() throws Exception {
        String no = bookOk("P20260001", "张桂芳", "13800000001", "D001", 1, 0, "CONF-TC13");

        JsonResponse r = getJson("/api/v1/appointments/" + no);

        assertThat(r.status()).isEqualTo(200);
        JsonNode a = r.data();
        assertThat(a.path("appointmentNo").asText()).isEqualTo(no);
        assertThat(a.path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(a.path("weekday").asText()).isNotBlank();
        assertThat(a.path("history").size()).isEqualTo(1);
        assertThat(a.path("history").get(0).path("detail").asText()).contains("预约");
    }

    @Test
    @DisplayName("TC-14 重复提交同一确认编号：只办理一次，第二次返回首次结果且不再扣减余量")
    void bookSameConfirmId_replaysWithoutSecondDeduction() throws Exception {
        SlotView target = availableSlot("D001", 1, 0);
        Map<String, Object> body = bookBody("P20260001", "张桂芳", "13800000001", "H001", "D001",
                target.slotId(), "CONF-TC14");

        JsonResponse first = postJson("/api/v1/appointments", body);
        int afterFirst = remaining(target.slotId());
        JsonResponse second = postJson("/api/v1/appointments", body);

        assertThat(first.status()).isEqualTo(201);
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.success()).isTrue();
        assertThat(second.data().path("replayed").asBoolean()).isTrue();
        assertThat(second.data().path("appointment").path("appointmentNo").asText())
                .isEqualTo(first.data().path("appointment").path("appointmentNo").asText());
        assertThat(second.message()).contains("未重复扣减号源");
        assertThat(remaining(target.slotId())).isEqualTo(afterFirst).isEqualTo(3);

        JsonResponse list = getJson("/api/v1/appointments", "userId", "P20260001");
        assertThat(list.data().path("total").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("TC-15 重复预约拦截：同一就诊人同科室同日再次预约返回 409 DUPLICATE_APPOINTMENT")
    void bookDuplicateSameDaySameDepartment_rejected() throws Exception {
        SlotView firstSlot = availableSlot("D001", 1, 0);
        SlotView secondSlot = availableSlot("D001", 1, 1);
        String firstNo = bookOk("P20260001", "张桂芳", "13800000001", "D001", 1, 0, "CONF-TC15-A");
        int secondBefore = remaining(secondSlot.slotId());

        JsonResponse r = postJson("/api/v1/appointments", bookBody("P20260001", "张桂芳", "13800000001",
                "H001", "D001", secondSlot.slotId(), "CONF-TC15-B"));

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.success()).isFalse();
        assertThat(r.code()).isEqualTo("DUPLICATE_APPOINTMENT");
        assertThat(r.message()).contains("已有有效预约").contains(firstNo);
        assertThat(r.data().path("existingAppointment").path("appointmentNo").asText()).isEqualTo(firstNo);
        assertThat(r.data().path("duplicateRule").asText()).contains("同一日期");
        assertThat(remaining(secondSlot.slotId())).isEqualTo(secondBefore);
        assertThat(getJson("/api/v1/appointments", "userId", "P20260001").data().path("total").asInt()).isEqualTo(1);
        assertThat(firstSlot.slotId()).isNotEqualTo(secondSlot.slotId());
    }

    @Test
    @DisplayName("TC-16 号源已约满：返回 409 SLOT_FULL 并给出可选日期与时段")
    void bookFullSlot_rejectedWithAlternatives() throws Exception {
        SlotView full = slot("D001", 2, null, "full", 0);

        JsonResponse r = postJson("/api/v1/appointments", bookBody("P20260002", "李建国", "13900000002",
                "H001", "D001", full.slotId(), "CONF-TC16"));

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("SLOT_FULL");
        assertThat(r.message()).contains("号源已约满");
        JsonNode data = r.data();
        assertThat(data.path("slot").path("status").asText()).isEqualTo("full");
        JsonNode alternatives = data.path("alternatives");
        assertThat(alternatives.path("otherDates").size()).isPositive();
        assertThat(alternatives.path("otherDates").get(0).path("slots").size()).isPositive();
        assertThat(alternatives.path("summary").asText()).isNotBlank();
        assertThat(r.message()).contains(alternatives.path("otherDates").get(0).path("date").asText());
    }

    @Test
    @DisplayName("TC-17 停诊号源不可预约：返回 409 SLOT_CLOSED")
    void bookClosedSlot_rejected() throws Exception {
        SlotView closed = slot("D003", 2, null, "closed", 0);

        JsonResponse r = postJson("/api/v1/appointments", bookBody("P20260002", "李建国", "13900000002",
                "H001", "D003", closed.slotId(), "CONF-TC17"));

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("SLOT_CLOSED");
        assertThat(r.message()).contains("停诊");
        assertThat(r.data().path("slot").path("status").asText()).isEqualTo("closed");
        assertThat(r.data().path("alternatives").path("otherDates").size()).isPositive();
    }

    @Test
    @DisplayName("TC-18 预约不存在的医院：返回 404 HOSPITAL_NOT_FOUND")
    void bookUnknownHospital_rejected() throws Exception {
        SlotView target = availableSlot("D001", 1, 0);

        JsonResponse r = postJson("/api/v1/appointments", bookBody("P20260002", "李建国", "13900000002",
                "H999", "D001", target.slotId(), "CONF-TC18"));

        assertThat(r.status()).isEqualTo(404);
        assertThat(r.code()).isEqualTo("HOSPITAL_NOT_FOUND");
        assertThat(remaining(target.slotId())).isEqualTo(4);
    }

    @Test
    @DisplayName("TC-19 号源与所选科室不匹配：返回 400 SLOT_DEPARTMENT_MISMATCH")
    void bookSlotNotBelongToDepartment_rejected() throws Exception {
        SlotView otherDeptSlot = availableSlot("D002", 1, 0);

        JsonResponse r = postJson("/api/v1/appointments", bookBody("P20260002", "李建国", "13900000002",
                "H001", "D001", otherDeptSlot.slotId(), "CONF-TC19"));

        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("SLOT_DEPARTMENT_MISMATCH");
        assertThat(r.message()).contains("不属于");
        assertThat(remaining(otherDeptSlot.slotId())).isEqualTo(5);
    }

    @Test
    @DisplayName("TC-20 预约不存在的号源：返回 404 SLOT_NOT_FOUND")
    void bookUnknownSlot_rejected() throws Exception {
        JsonResponse r = postJson("/api/v1/appointments", bookBody("P20260002", "李建国", "13900000002",
                "H001", "D001", "D001-20990101-01", "CONF-TC20"));

        assertThat(r.status()).isEqualTo(404);
        assertThat(r.code()).isEqualTo("SLOT_NOT_FOUND");
        assertThat(r.message()).contains("未找到号源时段");
    }

    @Test
    @DisplayName("TC-21 缺少必填字段：返回 400 VALIDATION_ERROR 并指出缺失字段")
    void bookMissingPhone_fieldValidationError() throws Exception {
        SlotView target = availableSlot("D001", 1, 0);
        Map<String, Object> body = bookBody("P20260002", "李建国", "13900000002", "H001", "D001",
                target.slotId(), "CONF-TC21");
        body.remove("phone");

        JsonResponse r = postJson("/api/v1/appointments", body);

        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("VALIDATION_ERROR");
        assertThat(r.message()).contains("手机号");
        assertThat(r.data().path("errors").get(0).asText()).contains("phone");
        assertThat(remaining(target.slotId())).isEqualTo(4);
    }

    @Test
    @DisplayName("TC-22 手机号与姓名格式非法：返回 400 VALIDATION_ERROR 并说明改法")
    void bookInvalidPhoneAndName_fieldValidationError() throws Exception {
        SlotView target = availableSlot("D001", 1, 0);

        JsonResponse badPhone = postJson("/api/v1/appointments", bookBody("P20260002", "李建国", "12345",
                "H001", "D001", target.slotId(), "CONF-TC22-A"));
        JsonResponse badName = postJson("/api/v1/appointments", bookBody("P20260002", "李", "13900000002",
                "H001", "D001", target.slotId(), "CONF-TC22-B"));

        assertThat(badPhone.status()).isEqualTo(400);
        assertThat(badPhone.code()).isEqualTo("VALIDATION_ERROR");
        assertThat(badPhone.message()).contains("手机号需为 11 位中国大陆手机号");
        assertThat(badName.status()).isEqualTo(400);
        assertThat(badName.code()).isEqualTo("VALIDATION_ERROR");
        assertThat(badName.message()).contains("就诊人姓名长度需为 2-20 个字符");
        assertThat(remaining(target.slotId())).isEqualTo(4);
    }

    @Test
    @DisplayName("TC-23 有效预约达到上限：同一就诊人第 6 个有效预约返回 409 ACTIVE_LIMIT_EXCEEDED")
    void bookActiveLimitExceeded_rejected() throws Exception {
        String[][] plan = {
                {"D001", "1", "P20260901", "赵老太", "13700000001"},
                {"D002", "1", "P20260901", "赵老太", "13700000001"},
                {"D003", "1", "P20260901", "赵老太", "13700000001"},
                {"D004", "1", "P20260901", "赵老太", "13700000001"},
                {"D005", "1", "P20260901", "赵老太", "13700000001"}
        };
        for (int i = 0; i < plan.length; i++) {
            bookOk(plan[i][2], plan[i][3], plan[i][4], plan[i][0], Integer.parseInt(plan[i][1]), 0, "CONF-TC23-" + i);
        }
        SlotView sixth = availableSlot("D007", 1, 0);

        JsonResponse r = postJson("/api/v1/appointments", bookBody("P20260901", "赵老太", "13700000001",
                "H003", "D007", sixth.slotId(), "CONF-TC23-5"));

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("ACTIVE_LIMIT_EXCEEDED");
        assertThat(r.message()).contains("达到上限").contains("5");
        assertThat(r.data().path("limit").asInt()).isEqualTo(5);
        assertThat(remaining(sixth.slotId())).isEqualTo(4);
        assertThat(getJson("/api/v1/appointments", "userId", "P20260901").data().path("total").asInt()).isEqualTo(5);
    }

    @Test
    @DisplayName("TC-24 同科室不同日期预约：不受重复预约规则限制，两次均成功")
    void bookSameDepartmentDifferentDate_allowed() throws Exception {
        String first = bookOk("P20260001", "张桂芳", "13800000001", "D001", 1, 0, "CONF-TC24-A");
        String second = bookOk("P20260001", "张桂芳", "13800000001", "D001", 4, 0, "CONF-TC24-B");

        assertThat(first).isNotEqualTo(second);
        JsonResponse list = getJson("/api/v1/appointments", "userId", "P20260001");
        assertThat(list.data().path("total").asInt()).isEqualTo(2);
        assertThat(list.data().path("appointments").get(0).path("date").asText()).isEqualTo(d(4));
    }
}
