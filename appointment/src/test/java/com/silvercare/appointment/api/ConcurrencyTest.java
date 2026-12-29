package com.silvercare.appointment.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.silvercare.appointment.common.BusinessException;
import com.silvercare.appointment.dto.BookAppointmentRequest;
import com.silvercare.appointment.dto.BookResult;
import com.silvercare.appointment.dto.CancelRequest;
import com.silvercare.appointment.dto.RescheduleRequest;
import com.silvercare.appointment.dto.ServiceResult;
import com.silvercare.appointment.dto.SlotView;
import com.silvercare.appointment.support.ApiTestBase;

/**
 * 并发一致性测试（需求 NFR-01 并发抢号、NFR-02 确认编号去重、NFR-03 取消/改期的状态迁移只生效一次）。
 */
class ConcurrencyTest extends ApiTestBase {

    private record Outcome(boolean success, String code, String appointmentNo, boolean replayed, String detail) {
    }

    private record ActionOutcome(boolean success, String code, String detail) {
    }

    /** 并发执行任意业务动作，捕获业务异常码与意外异常。 */
    private List<ActionOutcome> runActions(int threads, java.util.function.IntFunction<ActionOutcome> action)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ActionOutcome>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    try {
                        return action.apply(idx);
                    } catch (BusinessException ex) {
                        return new ActionOutcome(false, ex.code().name(), ex.getMessage());
                    } catch (Exception ex) {
                        return new ActionOutcome(false, "UNEXPECTED", ex.getClass().getSimpleName() + ": " + ex.getMessage());
                    }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<ActionOutcome> outcomes = new ArrayList<>();
            for (Future<ActionOutcome> f : futures) {
                outcomes.add(f.get(60, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private List<Outcome> runConcurrently(int threads, java.util.function.IntFunction<BookAppointmentRequest> requestFactory)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Outcome>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    BookAppointmentRequest req = requestFactory.apply(idx);
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    try {
                        ServiceResult<BookResult> result = appointmentService.book(req);
                        BookResult data = result.data();
                        return new Outcome(true, "OK", data.appointment().appointmentNo(), data.replayed(), "");
                    } catch (BusinessException ex) {
                        return new Outcome(false, ex.code().name(), null, false, ex.getMessage());
                    } catch (Exception ex) {
                        return new Outcome(false, "UNEXPECTED", null, false, ex.getClass().getSimpleName() + ": " + ex.getMessage());
                    }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> f : futures) {
                outcomes.add(f.get(60, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("TC-47 并发预约最后一个号源：20 个请求只有 1 个成功，其余 SLOT_FULL，余量不为负")
    void concurrentBookLastSlot_onlyOneSucceeds() throws Exception {
        SlotView last = availableSlot("D004", 4, 0);
        assertThat(last.remaining()).isEqualTo(1);
        assertThat(last.capacity() - last.booked()).isEqualTo(1);
        int threads = 20;

        List<Outcome> outcomes = runConcurrently(threads, idx -> new BookAppointmentRequest(
                String.format("P2026%04d", 1000 + idx), "测试老人" + idx, String.format("1380000%04d", 1000 + idx),
                "H001", "D004", last.slotId(), "CONF-CONC-" + idx, null));

        long success = outcomes.stream().filter(Outcome::success).count();
        long slotFull = outcomes.stream().filter(o -> "SLOT_FULL".equals(o.code())).count();
        long unexpected = outcomes.stream().filter(o -> "UNEXPECTED".equals(o.code())).count();

        assertThat(unexpected).as("不应出现非业务异常：%s", outcomes.stream().filter(o -> "UNEXPECTED".equals(o.code())).map(Outcome::detail).toList()).isZero();
        assertThat(success).isEqualTo(1);
        assertThat(slotFull).isEqualTo(threads - 1);
        assertThat(remaining(last.slotId())).isZero();
        assertThat(slotQueryService.getSlot(last.slotId()).data().booked()).isEqualTo(last.capacity());
        assertThat(appointmentService.list(null, null).data().total()).isEqualTo(1);
        assertThat(getJson("/api/v1/slots/" + last.slotId()).data().path("status").asText()).isEqualTo("full");
    }

    @Test
    @DisplayName("TC-48 并发重复提交同一确认编号：10 个请求只生成 1 张预约单，余量只扣减 1 次")
    void concurrentSameConfirmId_onlyOneAppointment() throws Exception {
        SlotView target = availableSlot("D001", 1, 0);
        int before = remaining(target.slotId());
        int threads = 10;
        BookAppointmentRequest same = new BookAppointmentRequest("P20262001", "张阿姨", "13800002001", "H001", "D001",
                target.slotId(), "CONF-SAME-001", null);

        List<Outcome> outcomes = runConcurrently(threads, idx -> same);

        long unexpected = outcomes.stream().filter(o -> "UNEXPECTED".equals(o.code())).count();
        assertThat(unexpected).as("不应出现非业务异常：%s", outcomes.stream().filter(o -> "UNEXPECTED".equals(o.code())).map(Outcome::detail).toList()).isZero();
        assertThat(outcomes).allMatch(Outcome::success);
        assertThat(outcomes.stream().filter(Outcome::replayed).count()).isEqualTo(threads - 1);
        Set<String> appointmentNos = new HashSet<>();
        outcomes.forEach(o -> appointmentNos.add(o.appointmentNo()));
        assertThat(appointmentNos).hasSize(1);
        assertThat(remaining(target.slotId())).isEqualTo(before - 1);
        assertThat(appointmentService.list("P20262001", null).data().total()).isEqualTo(1);
    }

    @Test
    @DisplayName("TC-49 并发取消同一预约单：仅 1 次成功，号源只恢复 1 次，其余返回 APPOINTMENT_NOT_ACTIVE")
    void concurrentCancelSameAppointment_releasesSlotOnlyOnce() throws Exception {
        SlotView target = availableSlot("D001", 1, 0);
        int before = remaining(target.slotId());
        String appointmentNo = bookOk("P20263001", "李奶奶", "13800003001", "D001", 1, 0, "CONF-CONC-CANCEL");
        assertThat(remaining(target.slotId())).isEqualTo(before - 1);
        int threads = 10;

        List<ActionOutcome> outcomes = runActions(threads, idx -> {
            appointmentService.cancel(appointmentNo, new CancelRequest("并发取消-" + idx));
            return new ActionOutcome(true, "OK", "");
        });

        long success = outcomes.stream().filter(ActionOutcome::success).count();
        long notActive = outcomes.stream().filter(o -> "APPOINTMENT_NOT_ACTIVE".equals(o.code())).count();
        long unexpected = outcomes.stream().filter(o -> "UNEXPECTED".equals(o.code())).count();
        assertThat(unexpected).as("不应出现非业务异常：%s", outcomes.stream().filter(o -> "UNEXPECTED".equals(o.code())).map(ActionOutcome::detail).toList()).isZero();
        assertThat(success).isEqualTo(1);
        assertThat(notActive).isEqualTo(threads - 1);
        assertThat(remaining(target.slotId())).as("号源只能恢复 1 次，不能因并发取消被多次释放").isEqualTo(before);
        var appointment = appointmentService.get(appointmentNo).data();
        assertThat(appointment.status()).isEqualTo("CANCELLED");
        assertThat(appointment.history().stream().filter(h -> "CANCEL".equals(h.action())).count()).isEqualTo(1);
    }

    @Test
    @DisplayName("TC-50 并发改期同一预约单到不同目标：仅 1 次成功，原号源只释放 1 次，目标号源只扣减 1 个")
    void concurrentRescheduleSameAppointment_onlyOneWins() throws Exception {
        SlotView origin = availableSlot("D001", 1, 0);
        int originBefore = remaining(origin.slotId());
        String appointmentNo = bookOk("P20263002", "赵大爷", "13800003002", "D001", 1, 0, "CONF-CONC-RESCHEDULE");
        assertThat(remaining(origin.slotId())).isEqualTo(originBefore - 1);

        List<SlotView> targets = List.of(availableSlot("D001", 1, 1), availableSlot("D001", 2, 0),
                availableSlot("D001", 4, 0), availableSlot("D001", 4, 1));
        List<Integer> targetBefore = targets.stream().map(s -> remaining(s.slotId())).toList();
        int threads = targets.size();

        List<ActionOutcome> outcomes = runActions(threads, idx -> {
            appointmentService.reschedule(appointmentNo, new RescheduleRequest(targets.get(idx).slotId(), "并发改期-" + idx));
            return new ActionOutcome(true, "OK", "");
        });

        long success = outcomes.stream().filter(ActionOutcome::success).count();
        long conflict = outcomes.stream().filter(o -> "CONCURRENT_MODIFICATION".equals(o.code())).count();
        long unexpected = outcomes.stream().filter(o -> "UNEXPECTED".equals(o.code())).count();
        assertThat(unexpected).as("不应出现非业务异常：%s", outcomes.stream().filter(o -> "UNEXPECTED".equals(o.code())).map(ActionOutcome::detail).toList()).isZero();
        assertThat(success).isEqualTo(1);
        assertThat(conflict).isEqualTo(threads - 1);
        assertThat(remaining(origin.slotId())).as("原号源只释放 1 次").isEqualTo(originBefore);
        int totalTargetDeducted = 0;
        for (int i = 0; i < targets.size(); i++) {
            totalTargetDeducted += targetBefore.get(i) - remaining(targets.get(i).slotId());
        }
        assertThat(totalTargetDeducted).as("只有成功的那次改期扣减 1 个目标号源，失败的改期已回滚").isEqualTo(1);
        var appointment = appointmentService.get(appointmentNo).data();
        assertThat(appointment.rescheduleCount()).isEqualTo(1);
        assertThat(appointment.history().stream().filter(h -> "RESCHEDULE".equals(h.action())).count()).isEqualTo(1);
    }
}
