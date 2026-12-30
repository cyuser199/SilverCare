package com.silvercare.appointment.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.silvercare.appointment.dto.SlotView;
import com.silvercare.appointment.support.ApiTestBase;

/**
 * 改期、取消与预约列表接口测试（需求 FR-02、FR-03）。
 */
class RescheduleCancelApiTest extends ApiTestBase {

    @Test
    @DisplayName("TC-25 改期成功：预约单指向新号源，原时段余量恢复、新时段余量减少 1")
    void rescheduleSuccess_swapsSlotRemaining() throws Exception {
        SlotView oldSlot = availableSlot("D001", 1, 0);
        SlotView newSlot = availableSlot("D001", 4, 0);
        String no = bookOk("P20260001", "张桂芳", "13800000001", "D001", 1, 0, "CONF-TC25");
        int oldBefore = remaining(oldSlot.slotId());
        int newBefore = remaining(newSlot.slotId());

        JsonResponse r = postJson("/api/v1/appointments/" + no + "/reschedule",
                Map.of("newSlotId", newSlot.slotId(), "reason", "与复查时间冲突"));

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.success()).isTrue();
        assertThat(r.message()).contains("改期成功");
        JsonNode data = r.data();
        JsonNode appointment = data.path("appointment");
        assertThat(appointment.path("appointmentNo").asText()).isEqualTo(no);
        assertThat(appointment.path("slotId").asText()).isEqualTo(newSlot.slotId());
        assertThat(appointment.path("date").asText()).isEqualTo(d(4));
        assertThat(appointment.path("startTime").asText()).isEqualTo(newSlot.startTime().toString());
        assertThat(appointment.path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(appointment.path("rescheduleCount").asInt()).isEqualTo(1);
        assertThat(appointment.path("history").size()).isEqualTo(2);
        assertThat(appointment.path("history").get(1).path("action").asText()).isEqualTo("RESCHEDULE");
        assertThat(appointment.path("history").get(1).path("detail").asText()).contains("与复查时间冲突");

        assertThat(data.path("releasedSlot").path("slotId").asText()).isEqualTo(oldSlot.slotId());
        assertThat(data.path("releasedSlot").path("remaining").asInt()).isEqualTo(oldBefore + 1);
        assertThat(data.path("newSlot").path("remaining").asInt()).isEqualTo(newBefore - 1);
        assertThat(remaining(oldSlot.slotId())).isEqualTo(oldBefore + 1);
        assertThat(remaining(newSlot.slotId())).isEqualTo(newBefore - 1);
        assertThat(getJson("/api/v1/appointments", "userId", "P20260001").data().path("total").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("TC-26 改期到同一号源：返回 400 SAME_SLOT_RESCHEDULE")
    void rescheduleSameSlot_rejected() throws Exception {
        SlotView slot = availableSlot("D001", 1, 0);
        String no = bookOk("P20260001", "张桂芳", "13800000001", "D001", 1, 0, "CONF-TC26");

        JsonResponse r = postJson("/api/v1/appointments/" + no + "/reschedule", Map.of("newSlotId", slot.slotId()));

        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("SAME_SLOT_RESCHEDULE");
        assertThat(r.message()).contains("无需改期");
        assertThat(remaining(slot.slotId())).isEqualTo(3);
    }

    @Test
    @DisplayName("TC-27 改期到已满号源：返回 409 SLOT_FULL 并推荐可选日期时段，原预约保持不变")
    void rescheduleFullSlot_rejectedWithAlternatives() throws Exception {
        SlotView oldSlot = availableSlot("D001", 1, 0);
        SlotView fullSlot = slot("D001", 1, null, "full", 0);
        String no = bookOk("P20260001", "张桂芳", "13800000001", "D001", 1, 0, "CONF-TC27");

        JsonResponse r = postJson("/api/v1/appointments/" + no + "/reschedule", Map.of("newSlotId", fullSlot.slotId()));

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("SLOT_FULL");
        assertThat(r.message()).contains("无法改期").contains("号源已约满");
        JsonNode alternatives = r.data().path("alternatives");
        assertThat(alternatives.path("sameDateSlots").size()).isPositive();
        assertThat(alternatives.path("otherDates").size()).isPositive();
        assertThat(remaining(oldSlot.slotId())).isEqualTo(3);
        JsonResponse detail = getJson("/api/v1/appointments/" + no);
        assertThat(detail.data().path("slotId").asText()).isEqualTo(oldSlot.slotId());
        assertThat(detail.data().path("rescheduleCount").asInt()).isZero();
    }

    @Test
    @DisplayName("TC-28 跨科室改期：返回 400 RESCHEDULE_DEPT_MISMATCH")
    void rescheduleOtherDepartment_rejected() throws Exception {
        SlotView otherDept = availableSlot("D002", 1, 0);
        String no = bookOk("P20260001", "张桂芳", "13800000001", "D001", 1, 0, "CONF-TC28");

        JsonResponse r = postJson("/api/v1/appointments/" + no + "/reschedule",
                Map.of("newSlotId", otherDept.slotId()));

        assertThat(r.status()).isEqualTo(400);
        assertThat(r.code()).isEqualTo("RESCHEDULE_DEPT_MISMATCH");
        assertThat(r.message()).contains("同一医院同一科室");
        assertThat(remaining(otherDept.slotId())).isEqualTo(5);
    }

    @Test
    @DisplayName("TC-29 改期到当天已有其他有效预约的日期：返回 409 DUPLICATE_APPOINTMENT，余量不变")
    void rescheduleToDateWithAnotherActiveAppointment_rejected() throws Exception {
        SlotView day1SlotA = availableSlot("D001", 1, 0);
        SlotView day1SlotB = availableSlot("D001", 1, 1);
        bookOk("P20260005", "周大爷", "13500000005", "D001", 1, 0, "CONF-TC29-A");
        String movable = bookOk("P20260005", "周大爷", "13500000005", "D001", 4, 0, "CONF-TC29-B");
        int targetBefore = remaining(day1SlotB.slotId());

        JsonResponse r = postJson("/api/v1/appointments/" + movable + "/reschedule",
                Map.of("newSlotId", day1SlotB.slotId()));

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("DUPLICATE_APPOINTMENT");
        assertThat(r.message()).contains("已有其他有效预约");
        assertThat(r.data().path("existingAppointment").path("slotId").asText()).isEqualTo(day1SlotA.slotId());
        assertThat(remaining(day1SlotB.slotId())).isEqualTo(targetBefore);
        assertThat(getJson("/api/v1/appointments/" + movable).data().path("date").asText()).isEqualTo(d(4));
    }

    @Test
    @DisplayName("TC-30 取消成功：预约单状态变为已取消，号源余量恢复 1")
    void cancelSuccess_restoresSlotRemaining() throws Exception {
        SlotView target = availableSlot("D001", 1, 0);
        String no = bookOk("P20260001", "张桂芳", "13800000001", "D001", 1, 0, "CONF-TC30");
        assertThat(remaining(target.slotId())).isEqualTo(3);

        JsonResponse r = postJson("/api/v1/appointments/" + no + "/cancel", Map.of("reason", "临时住院"));

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.success()).isTrue();
        assertThat(r.message()).contains("取消成功").contains("号源已释放");
        JsonNode appointment = r.data().path("appointment");
        assertThat(appointment.path("status").asText()).isEqualTo("CANCELLED");
        assertThat(appointment.path("statusText").asText()).isEqualTo("已取消");
        assertThat(appointment.path("cancelReason").asText()).isEqualTo("临时住院");
        assertThat(appointment.path("cancelledAt").isNull()).isFalse();
        assertThat(appointment.path("history").size()).isEqualTo(2);
        assertThat(appointment.path("history").get(1).path("action").asText()).isEqualTo("CANCEL");
        assertThat(r.data().path("releasedSlot").path("remaining").asInt()).isEqualTo(4);
        assertThat(remaining(target.slotId())).isEqualTo(4);
    }

    @Test
    @DisplayName("TC-31 重复取消：返回 409 APPOINTMENT_NOT_ACTIVE，余量不会二次恢复")
    void cancelTwice_rejected() throws Exception {
        SlotView target = availableSlot("D001", 1, 0);
        String no = bookOk("P20260001", "张桂芳", "13800000001", "D001", 1, 0, "CONF-TC31");
        postJson("/api/v1/appointments/" + no + "/cancel", Map.of("reason", "第一次取消"));

        JsonResponse r = postJson("/api/v1/appointments/" + no + "/cancel", Map.of("reason", "重复点击"));

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("APPOINTMENT_NOT_ACTIVE");
        assertThat(r.message()).contains("已取消").contains("无法取消");
        assertThat(remaining(target.slotId())).isEqualTo(4);
    }

    @Test
    @DisplayName("TC-32 已取消预约不可改期：返回 409 APPOINTMENT_NOT_ACTIVE")
    void rescheduleCancelledAppointment_rejected() throws Exception {
        SlotView target = availableSlot("D001", 1, 0);
        SlotView other = availableSlot("D001", 4, 0);
        String no = bookOk("P20260001", "张桂芳", "13800000001", "D001", 1, 0, "CONF-TC32");
        postJson("/api/v1/appointments/" + no + "/cancel", Map.of("reason", "不去了"));

        JsonResponse r = postJson("/api/v1/appointments/" + no + "/reschedule", Map.of("newSlotId", other.slotId()));

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.code()).isEqualTo("APPOINTMENT_NOT_ACTIVE");
        assertThat(r.message()).contains("已取消").contains("无法改期");
        assertThat(remaining(target.slotId())).isEqualTo(4);
        assertThat(remaining(other.slotId())).isEqualTo(5);
    }

    @Test
    @DisplayName("TC-33 取消后同一就诊人可重新预约该号源：201 成功，余量再次扣减")
    void rebookAfterCancel_succeeds() throws Exception {
        SlotView target = availableSlot("D001", 1, 0);
        String firstNo = bookOk("P20260001", "张桂芳", "13800000001", "D001", 1, 0, "CONF-TC33-A");
        postJson("/api/v1/appointments/" + firstNo + "/cancel", Map.of("reason", "时间调整"));
        assertThat(remaining(target.slotId())).isEqualTo(4);

        JsonResponse r = postJson("/api/v1/appointments", bookBody("P20260001", "张桂芳", "13800000001",
                "H001", "D001", target.slotId(), "CONF-TC33-B"));

        assertThat(r.status()).isEqualTo(201);
        assertThat(r.data().path("appointment").path("appointmentNo").asText()).isNotEqualTo(firstNo);
        assertThat(remaining(target.slotId())).isEqualTo(3);
        assertThat(getJson("/api/v1/appointments/" + firstNo).data().path("status").asText())
                .isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("TC-34 操作不存在的预约单：查询、改期、取消均返回 404 APPOINTMENT_NOT_FOUND")
    void operationsOnUnknownAppointment_rejected() throws Exception {
        SlotView target = availableSlot("D001", 4, 0);
        String unknown = "APT-20990101-9999";

        JsonResponse get = getJson("/api/v1/appointments/" + unknown);
        JsonResponse reschedule = postJson("/api/v1/appointments/" + unknown + "/reschedule",
                Map.of("newSlotId", target.slotId()));
        JsonResponse cancel = postJson("/api/v1/appointments/" + unknown + "/cancel", Map.of("reason", "测试"));

        assertThat(get.status()).isEqualTo(404);
        assertThat(get.code()).isEqualTo("APPOINTMENT_NOT_FOUND");
        assertThat(reschedule.status()).isEqualTo(404);
        assertThat(reschedule.code()).isEqualTo("APPOINTMENT_NOT_FOUND");
        assertThat(cancel.status()).isEqualTo(404);
        assertThat(cancel.code()).isEqualTo("APPOINTMENT_NOT_FOUND");
        assertThat(remaining(target.slotId())).isEqualTo(5);
    }

    @Test
    @DisplayName("TC-35 预约列表按就诊人与状态筛选：只返回符合条件的预约单")
    void listAppointments_filterByUserAndStatus() throws Exception {
        String no1 = bookOk("P20260006", "陈阿姨", "13300000006", "D001", 1, 0, "CONF-TC35-A");
        bookOk("P20260006", "陈阿姨", "13300000006", "D002", 1, 0, "CONF-TC35-B");
        bookOk("P20260008", "孙叔叔", "13200000008", "D003", 1, 0, "CONF-TC35-C");
        postJson("/api/v1/appointments/" + no1 + "/cancel", Map.of("reason", "改去社区医院"));

        JsonResponse all = getJson("/api/v1/appointments", "userId", "P20260006");
        JsonResponse cancelled = getJson("/api/v1/appointments", "userId", "P20260006", "status", "CANCELLED");
        JsonResponse badStatus = getJson("/api/v1/appointments", "userId", "P20260006", "status", "UNKNOWN");

        assertThat(all.status()).isEqualTo(200);
        assertThat(all.data().path("total").asInt()).isEqualTo(2);
        assertThat(cancelled.data().path("total").asInt()).isEqualTo(1);
        assertThat(cancelled.data().path("appointments").get(0).path("appointmentNo").asText()).isEqualTo(no1);
        assertThat(cancelled.data().path("appointments").get(0).path("status").asText()).isEqualTo("CANCELLED");
        assertThat(badStatus.status()).isEqualTo(400);
        assertThat(badStatus.code()).isEqualTo("VALIDATION_ERROR");
    }
}
