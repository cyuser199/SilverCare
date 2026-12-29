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
import com.silvercare.appointment.dto.ServiceResult;
import com.silvercare.appointment.dto.SlotView;
import com.silvercare.appointment.support.ApiTestBase;

/**
 * 并发一致性测试（需求 NFR-01 并发抢号、NFR-02 确认编号去重）。
 */
class ConcurrencyTest extends ApiTestBase {

    private record Outcome(boolean success, String code, String appointmentNo, boolean replayed, String detail) {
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
}
