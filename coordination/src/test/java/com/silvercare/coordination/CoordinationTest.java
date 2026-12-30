package com.silvercare.coordination;

import static com.silvercare.coordination.CoordinationModels.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class CoordinationTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-30T01:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final ObjectMapper json = JsonMapper.builder().findAndAddModules().build();
    private CoordinationService service;
    private MockHttpSession session;

    @BeforeEach
    void setUp() {
        service = new CoordinationService(clock);
        session = new MockHttpSession();
    }

    @Test
    void conflictReturnsFreeAlternativesWithoutAConfirmationToken() {
        Reply reply = service.preview(plan(9, 30, true, false, "无"), session);
        assertThat(reply.state()).isEqualTo(State.CONFLICT);
        assertThat(reply.token()).isNull();
        assertThat(reply.conflicts()).extracting(Event::title).containsExactly("模拟社区活动");
        assertThat(reply.alternatives()).hasSize(3);
        for (LocalDateTime time : reply.alternatives()) {
            assertThat(service.preview(plan(time, true, false, "无"), session).state()).isEqualTo(State.REVIEW);
        }
        assertThat(service.conflict(service.seedDay())).hasSize(1);
    }

    @Test
    void confirmsOnceAndCreatesBothReminders() {
        Plan plan = plan(13, 0, true, true, "女儿");
        Reply review = service.preview(plan, session);
        assertThat(review.state()).isEqualTo(State.REVIEW);
        assertThat(review.recipient().maskedContact()).isEqualTo("138****1001");
        assertThat(review.notificationText()).contains("需要陪同");
        assertThat(review.travel().departure()).isEqualTo(service.seedDay().atTime(12, 15));
        assertThat(review.travel().materials()).contains("用药清单");
        assertThat(service.conflict(service.seedDay())).hasSize(1);
        assertThat(service.result(review.token(), session).state()).isEqualTo(State.REVIEW);

        Reply confirmed = service.confirm(review.token(), session);
        assertThat(confirmed.state()).isEqualTo(State.DONE);
        assertThat(confirmed.card().reminder()).isEqualTo(Outcome.CREATED);
        assertThat(confirmed.card().notification()).isEqualTo(Outcome.SENT);
        assertThat(confirmed.card().reminders()).extracting(Reminder::time)
                .containsExactly(service.seedDay().atTime(12, 15), service.seedDay().atTime(12, 40));
        assertThat(service.confirm(review.token(), session)).isEqualTo(confirmed);
        assertThat(service.result(review.token(), session)).isEqualTo(confirmed);
        assertThat(service.conflict(service.seedDay())).hasSize(2);
    }

    @Test
    void retryOnlyUpdatesFailedNotificationAndIsRepeatable() {
        UUID token = service.preview(plan(13, 0, true, true, "儿子"), session).token();
        Card first = service.confirm(token, session).card();
        assertThat(first.notification()).isEqualTo(Outcome.FAILED);
        Reply retried = service.retryNotification(token, session);
        assertThat(retried.card().notification()).isEqualTo(Outcome.SENT);
        assertThat(retried.card().reminders()).isEqualTo(first.reminders());
        assertThat(service.retryNotification(token, session)).isEqualTo(retried);
        assertThat(service.conflict(service.seedDay())).hasSize(2);
    }

    @Test
    void supersededOrForeignConfirmationCannotWrite() {
        UUID original = service.preview(plan(13, 0, false, false, "无"), session).token();
        assertThat(service.confirm(original, new MockHttpSession()).state()).isEqualTo(State.INVALID);
        service.preview(plan(9, 30, false, false, "无"), session);
        assertThat(service.confirm(original, session).state()).isEqualTo(State.INVALID);
        assertThat(service.retryNotification(original, session).state()).isEqualTo(State.INVALID);
        assertThat(service.confirm(null, session).state()).isEqualTo(State.INVALID);
        assertThat(service.conflict(service.seedDay())).hasSize(1);
    }

    @Test
    void confirmationRechecksScheduleChangedByAnotherSession() {
        Plan plan = plan(13, 0, false, true, "无");
        MockHttpSession second = new MockHttpSession();
        UUID first = service.preview(plan, session).token();
        UUID other = service.preview(plan, second).token();
        Card card = service.confirm(first, session).card();
        assertThat(card.notification()).isEqualTo(Outcome.NOT_REQUESTED);
        assertThat(card.reminder()).isEqualTo(Outcome.NOT_REQUESTED);
        assertThat(card.plan().accompany()).isTrue();
        assertThat(service.confirm(other, second).state()).isEqualTo(State.CONFLICT);
        assertThat(service.conflict(service.seedDay())).hasSize(2);
    }

    @Test
    void unauthorizedFamilyAndPastDepartureAreRejected() {
        assertThat(service.preview(plan(13, 0, true, false, "陌生人"), session).state()).isEqualTo(State.ERROR);
        LocalDateTime today = LocalDateTime.now(clock);
        assertThat(service.preview(plan(today.plusMinutes(10), true, false, "无"), session).state())
                .isEqualTo(State.ERROR);
        assertThat(service.conflict(service.seedDay())).hasSize(1);
    }

    @Test
    void httpPreviewConfirmAndScheduleUseTheSameSession() throws Exception {
        MockMvc api = MockMvcBuilders.standaloneSetup(new CoordinationController(service)).build();
        var review = api.perform(post("/api/coordination/preview").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"hospital":"市一医院","department":"眼科","appointment":"2026-12-31T13:00",
                                 "origin":"CENTRAL","transport":"BUS","remind":true,"accompany":false,"recipient":"女儿"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("REVIEW"))
                .andReturn().getResponse();
        String token = json.readTree(review.getContentAsByteArray()).path("token").asText();
        api.perform(post("/api/coordination/confirm").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.card.notification").value("SENT"));
        api.perform(get("/api/coordination/schedule").param("day", "2026-12-31"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
    }

    private Plan plan(int hour, int minute, boolean remind, boolean accompany, String recipient) {
        return plan(service.seedDay().atTime(hour, minute), remind, accompany, recipient);
    }

    private static Plan plan(LocalDateTime time, boolean remind, boolean accompany, String recipient) {
        return new Plan("市一医院", "眼科", time, Origin.CENTRAL, Transport.BUS, remind, accompany, recipient);
    }
}
