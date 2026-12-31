package com.silvercare.coordination;

import static com.silvercare.coordination.CoordinationModels.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import jakarta.servlet.http.Cookie;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class CoordinationTest {
    private static final String USER_SESSION = "fictional-session";
    private static final Family DAUGHTER = new Family("女儿", "模拟家属甲", "138****1001");
    private static final Family SON = new Family("儿子", "模拟家属乙", "139****1002");
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-30T01:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private final ObjectMapper json = JsonMapper.builder().findAndAddModules().build();
    private CoordinationService service;
    private UserFamilyClient familyClient;
    private MockHttpSession session;

    @BeforeEach
    void setUp() {
        familyClient = mock(UserFamilyClient.class);
        when(familyClient.authorized(1L, USER_SESSION)).thenReturn(
                Optional.of(new UserFamilyClient.Authorization(0, DAUGHTER)));
        when(familyClient.authorized(2L, USER_SESSION)).thenReturn(
                Optional.of(new UserFamilyClient.Authorization(0, SON)));
        service = new CoordinationService(clock, familyClient);
        session = new MockHttpSession();
    }

    @Test
    void conflictReturnsFreeAlternativesWithoutAConfirmationToken() {
        Reply reply = service.preview(plan(9, 30, true, false, "无"), session, USER_SESSION);
        assertThat(reply.state()).isEqualTo(State.CONFLICT);
        assertThat(reply.token()).isNull();
        assertThat(reply.conflicts()).extracting(Event::title).containsExactly("模拟社区活动");
        assertThat(reply.alternatives()).hasSize(3);
        for (LocalDateTime time : reply.alternatives()) {
            assertThat(service.preview(plan(time, true, false, "无"), session, USER_SESSION).state()).isEqualTo(State.REVIEW);
        }
        assertThat(service.conflict(service.seedDay())).hasSize(1);
    }

    @Test
    void confirmsOnceAndCreatesBothReminders() {
        Plan plan = plan(13, 0, true, true, "女儿");
        Reply review = service.preview(plan, session, USER_SESSION);
        assertThat(review.state()).isEqualTo(State.REVIEW);
        assertThat(review.recipient().maskedContact()).isEqualTo("138****1001");
        assertThat(review.notificationText()).contains("需要陪同");
        assertThat(review.travel().departure()).isEqualTo(service.seedDay().atTime(12, 15));
        assertThat(review.travel().materials()).contains("用药清单");
        assertThat(service.conflict(service.seedDay())).hasSize(1);
        assertThat(service.result(review.token(), session, USER_SESSION).state()).isEqualTo(State.REVIEW);

        Reply confirmed = service.confirm(review.token(), session, USER_SESSION);
        assertThat(confirmed.state()).isEqualTo(State.DONE);
        assertThat(confirmed.card().reminder()).isEqualTo(Outcome.CREATED);
        assertThat(confirmed.card().notification()).isEqualTo(Outcome.SENT);
        assertThat(confirmed.card().reminders()).extracting(Reminder::time)
                .containsExactly(service.seedDay().atTime(12, 15), service.seedDay().atTime(12, 40));
        assertThat(service.confirm(review.token(), session, USER_SESSION)).isEqualTo(confirmed);
        assertThat(service.result(review.token(), session, USER_SESSION)).isEqualTo(confirmed);
        assertThat(service.conflict(service.seedDay())).hasSize(2);
    }

    @Test
    void retryOnlyUpdatesFailedNotificationAndIsRepeatable() {
        UUID token = service.preview(plan(13, 0, true, true, "儿子"), session, USER_SESSION).token();
        Card first = service.confirm(token, session, USER_SESSION).card();
        assertThat(first.notification()).isEqualTo(Outcome.FAILED);
        Reply retried = service.retryNotification(token, session, USER_SESSION);
        assertThat(retried.card().notification()).isEqualTo(Outcome.SENT);
        assertThat(retried.card().reminders()).isEqualTo(first.reminders());
        assertThat(service.retryNotification(token, session, USER_SESSION)).isEqualTo(retried);
        assertThat(service.conflict(service.seedDay())).hasSize(2);
    }

    @Test
    void supersededOrForeignConfirmationCannotWrite() {
        UUID original = service.preview(plan(13, 0, false, false, "无"), session, USER_SESSION).token();
        assertThat(service.confirm(original, new MockHttpSession(), USER_SESSION).state()).isEqualTo(State.INVALID);
        service.preview(plan(9, 30, false, false, "无"), session, USER_SESSION);
        assertThat(service.confirm(original, session, USER_SESSION).state()).isEqualTo(State.INVALID);
        assertThat(service.retryNotification(original, session, USER_SESSION).state()).isEqualTo(State.INVALID);
        assertThat(service.confirm(null, session, USER_SESSION).state()).isEqualTo(State.INVALID);
        assertThat(service.conflict(service.seedDay())).hasSize(1);
    }

    @Test
    void confirmationRechecksScheduleChangedByAnotherSession() {
        Plan plan = plan(13, 0, false, true, "无");
        MockHttpSession second = new MockHttpSession();
        UUID first = service.preview(plan, session, USER_SESSION).token();
        UUID other = service.preview(plan, second, USER_SESSION).token();
        Card card = service.confirm(first, session, USER_SESSION).card();
        assertThat(card.notification()).isEqualTo(Outcome.NOT_REQUESTED);
        assertThat(card.reminder()).isEqualTo(Outcome.NOT_REQUESTED);
        assertThat(card.plan().accompany()).isTrue();
        assertThat(service.confirm(other, second, USER_SESSION).state()).isEqualTo(State.CONFLICT);
        assertThat(service.conflict(service.seedDay())).hasSize(2);
    }

    @Test
    void unauthorizedFamilyAndPastDepartureAreRejected() {
        assertThat(service.preview(plan(13, 0, true, false, "陌生人"), session, USER_SESSION).state()).isEqualTo(State.ERROR);
        LocalDateTime today = LocalDateTime.now(clock);
        assertThat(service.preview(plan(today.plusMinutes(10), true, false, "无"), session, USER_SESSION).state())
                .isEqualTo(State.ERROR);
        assertThat(service.conflict(service.seedDay())).hasSize(1);
    }

    @Test
    void httpPreviewConfirmAndScheduleUseTheSameSession() throws Exception {
        MockMvc api = MockMvcBuilders.standaloneSetup(new CoordinationController(service)).build();
        var review = api.perform(post("/api/coordination/preview").session(session).cookie(new Cookie(UserFamilyClient.SESSION_COOKIE, USER_SESSION))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"hospital":"市一医院","department":"眼科","appointment":"2026-12-31T13:00",
                                 "origin":"CENTRAL","transport":"BUS","remind":true,"accompany":false,"recipient":"女儿","familyId":1}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("REVIEW"))
                .andReturn().getResponse();
        String token = json.readTree(review.getContentAsByteArray()).path("token").asText();
        api.perform(post("/api/coordination/confirm").session(session).cookie(new Cookie(UserFamilyClient.SESSION_COOKIE, USER_SESSION))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.card.notification").value("SENT"));
        api.perform(get("/api/coordination/schedule").param("day", "2026-12-31"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void revokeAfterReviewBlocksFirstSendAndKeepsReminders() {
        UUID token = service.preview(plan(13, 0, true, true, "女儿"), session, USER_SESSION).token();
        when(familyClient.authorized(1L, USER_SESSION)).thenReturn(Optional.empty());

        Reply confirmed = service.confirm(token, session, USER_SESSION);
        assertThat(confirmed.state()).isEqualTo(State.DONE);
        assertThat(confirmed.card().notification()).isEqualTo(Outcome.BLOCKED);
        assertThat(confirmed.card().recipient()).isNull();
        assertThat(confirmed.card().reminders()).hasSize(2);
        assertThat(confirmed.actions()).doesNotContain(Action.RETRY_NOTIFICATION);
        assertThat(service.retryNotification(token, session, USER_SESSION)).isEqualTo(confirmed);
        assertThat(service.conflict(service.seedDay())).hasSize(2);
    }

    @Test
    void revokeBeforeRetryBlocksSendAndPreservesSchedule() {
        UUID token = service.preview(plan(13, 0, true, true, "儿子"), session, USER_SESSION).token();
        Card first = service.confirm(token, session, USER_SESSION).card();
        assertThat(first.notification()).isEqualTo(Outcome.FAILED);
        when(familyClient.authorized(2L, USER_SESSION)).thenReturn(Optional.empty());

        Reply retry = service.retryNotification(token, session, USER_SESSION);
        assertThat(retry.card().notification()).isEqualTo(Outcome.BLOCKED);
        assertThat(retry.card().reminders()).isEqualTo(first.reminders());
        assertThat(retry.actions()).isEmpty();
        assertThat(service.retryNotification(token, session, USER_SESSION)).isEqualTo(retry);
        assertThat(service.conflict(service.seedDay())).hasSize(2);
    }

    @Test
    void regrantDoesNotRevivePreviouslyReviewedPermissionVersion() {
        UUID token = service.preview(plan(13, 0, true, true, "女儿"), session, USER_SESSION).token();
        when(familyClient.authorized(1L, USER_SESSION)).thenReturn(
                Optional.of(new UserFamilyClient.Authorization(2, DAUGHTER)));
        assertThat(service.confirm(token, session, USER_SESSION).card().notification()).isEqualTo(Outcome.BLOCKED);
    }

    @Test
    void pendingAndCompletedNotificationsRejectAnotherUserSession() {
        UUID token = service.preview(plan(13, 0, true, true, "儿子"), session, USER_SESSION).token();
        assertThat(service.confirm(token, session, "other-session").state()).isEqualTo(State.INVALID);
        assertThat(service.confirm(token, session, USER_SESSION).card().notification()).isEqualTo(Outcome.FAILED);
        assertThat(service.result(token, session, null).state()).isEqualTo(State.INVALID);
        assertThat(service.retryNotification(token, session, "other-session").state()).isEqualTo(State.INVALID);
    }

    private Plan plan(int hour, int minute, boolean remind, boolean accompany, String recipient) {
        return plan(service.seedDay().atTime(hour, minute), remind, accompany, recipient);
    }

    private static Plan plan(LocalDateTime time, boolean remind, boolean accompany, String recipient) {
        Long familyId = switch (recipient) {
            case "女儿" -> 1L;
            case "儿子" -> 2L;
            default -> null;
        };
        return new Plan("市一医院", "眼科", time, Origin.CENTRAL, Transport.BUS, remind, accompany, recipient, familyId);
    }
}
