package com.silvercare.coordination;

import static com.silvercare.coordination.CoordinationModels.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Service;

@Service
public class CoordinationService {
    private static final String PENDING = "coordination.pending";
    private static final String COMPLETED = "coordination.completed";
    private static final int VISIT_MINUTES = 45;
    private static final int ARRIVAL_BUFFER = 20;
    private static final List<String> MATERIALS = List.of("身份证或社保卡", "既往检查报告", "用药清单");
    private final Clock clock;
    private final UserFamilyClient familyClient;
    private final LocalDate seedDay;
    private final List<Event> agenda = new ArrayList<>();
    private final Map<UUID, Delivery> simulatedOutbox = new HashMap<>();

    public CoordinationService(Clock clock, UserFamilyClient familyClient) {
        this.clock = clock;
        this.familyClient = familyClient;
        seedDay = LocalDate.now(clock).plusDays(1);
        agenda.add(new Event("模拟社区活动", seedDay.atTime(9, 0), seedDay.atTime(10, 0)));
    }

    public LocalDate seedDay() {
        return seedDay;
    }

    public synchronized List<Event> conflict(LocalDate day) {
        return agenda.stream()
                .filter(event -> overlaps(day.atStartOfDay(), day.plusDays(1).atStartOfDay(), event))
                .sorted(Comparator.comparing(Event::start))
                .toList();
    }

    public Travel departure(Plan plan) {
        int distanceAdjustment = plan.origin() == Origin.NORTH ? 15 : 0;
        int hospitalAdjustment = "市二医院".equals(plan.hospital()) ? 10 : 0;
        int minutes = switch (plan.transport()) {
            case WALK -> 35;
            case BUS -> 25;
            case CAR -> 15;
        };
        int travelMinutes = minutes + distanceAdjustment + hospitalAdjustment;
        return new Travel(plan.appointment().minusMinutes(travelMinutes + ARRIVAL_BUFFER),
                travelMinutes, ARRIVAL_BUFFER, MATERIALS);
    }

    public synchronized Reply preview(Plan plan, HttpSession session, String userSession) {
        session.removeAttribute(PENDING);
        String validationError = validate(plan);
        if (validationError != null) {
            return problem(State.ERROR, validationError);
        }
        Travel travel = departure(plan);
        if (!travel.departure().isAfter(LocalDateTime.now(clock))) {
            return problem(State.ERROR, "建议出发时间已经过去，请调整复诊时间。");
        }
        List<Event> conflicts = conflictsAt(plan.appointment(), travel);
        if (!conflicts.isEmpty()) {
            return new Reply(State.CONFLICT, "复诊或出行与已有日程冲突，请调整时间。备选时间仍需核实号源。",
                    null, plan, travel, null, null, conflicts, alternatives(plan, travel), null,
                    List.of(Action.ADJUST_PLAN));
        }
        UserFamilyClient.Authorization authorization = null;
        if (plan.familyId() != null) {
            authorization = familyClient.authorized(plan.familyId(), userSession)
                    .filter(entry -> plan.recipient().equals(entry.family().relation()))
                    .orElse(null);
            if (authorization == null) {
                return problem(State.ERROR, "无法核实所选家属的通知授权，请重新选择家属或选择不通知。");
            }
        }
        UUID token = UUID.randomUUID();
        Family family = authorization == null ? null : authorization.family();
        String notificationText = family == null ? null : "%s将于%s在%s%s复诊。%s".formatted(
                "模拟就诊人", plan.appointment().toString().replace('T', ' '), plan.hospital(), plan.department(),
                plan.accompany() ? "需要陪同。" : "仅通知复诊安排。");
        session.setAttribute(PENDING, new Pending(token, plan, travel, notificationText, authorization,
                authorization == null ? null : fingerprint(userSession),
                LocalDateTime.now(clock).plusMinutes(20)));
        return new Reply(State.REVIEW, "请核对日程、出发时间、提醒和家属通知。", token, plan, travel,
                family, notificationText, List.of(), List.of(), null, List.of(Action.ADJUST_PLAN));
    }

    public synchronized Reply confirm(UUID token, HttpSession session, String userSession) {
        Completed completed = completed(session).get(token);
        if (completed != null) {
            return sameSession(completed.userSession(), userSession)
                    ? done(completed.card()) : invalidSession();
        }
        Pending pending = (Pending) session.getAttribute(PENDING);
        if (token == null || pending == null || !pending.token().equals(token)
                || !sameSession(pending.userSession(), userSession)) {
            return problem(State.INVALID, "确认已失效，请重新核对计划。");
        }
        session.removeAttribute(PENDING);
        LocalDateTime now = LocalDateTime.now(clock);
        if (!pending.expiresAt().isAfter(now) || !pending.travel().departure().isAfter(now)) {
            return problem(State.INVALID, "确认已过期，请重新核对计划。");
        }
        Plan plan = pending.plan();
        List<Event> conflicts = conflictsAt(plan.appointment(), pending.travel());
        if (!conflicts.isEmpty()) {
            return new Reply(State.CONFLICT, "日程已发生变化，请调整复诊时间。备选时间仍需核实号源。",
                    null, plan, pending.travel(), null, null, conflicts, alternatives(plan, pending.travel()),
                    null, List.of(Action.ADJUST_PLAN));
        }
        agenda.add(new Event(plan.hospital() + " · " + plan.department() + "复诊",
                pending.travel().departure(), plan.appointment().plusMinutes(VISIT_MINUTES)));
        List<Reminder> reminders = plan.remind()
                ? List.of(new Reminder("出发提醒", pending.travel().departure()),
                          new Reminder("复诊提醒", plan.appointment().minusMinutes(ARRIVAL_BUFFER)))
                : List.of();
        var authorization = pending.authorization();
        Outcome notification = Outcome.NOT_REQUESTED;
        Family recipient = null;
        if (authorization != null) {
            if (stillAuthorized(plan, authorization, userSession)) {
                recipient = authorization.family();
                notification = sendNotification(token, recipient, pending.notificationText());
            } else {
                notification = Outcome.BLOCKED;
            }
        }
        Card card = new Card(plan, pending.travel(), reminders,
                plan.remind() ? Outcome.CREATED : Outcome.NOT_REQUESTED, notification, recipient);
        completed(session).put(token, new Completed(card, authorization, pending.userSession()));
        return done(card);
    }

    public synchronized Reply result(UUID token, HttpSession session, String userSession) {
        Completed completed = completed(session).get(token);
        if (completed != null) {
            return sameSession(completed.userSession(), userSession)
                    ? done(completed.card()) : invalidSession();
        }
        Pending pending = (Pending) session.getAttribute(PENDING);
        LocalDateTime now = LocalDateTime.now(clock);
        if (token != null && pending != null && pending.token().equals(token)
                && sameSession(pending.userSession(), userSession)
                && pending.expiresAt().isAfter(now) && pending.travel().departure().isAfter(now)) {
            return new Reply(State.REVIEW, "当前计划尚未办理，请重新核对后确认。", null, pending.plan(),
                    pending.travel(), null, null, List.of(), List.of(), null, List.of(Action.ADJUST_PLAN));
        }
        return problem(State.INVALID, "当前会话找不到此次办理结果，请先查看日程。");
    }

    public synchronized Reply retryNotification(UUID token, HttpSession session, String userSession) {
        Completed completed = completed(session).get(token);
        if (completed == null) {
            return problem(State.INVALID, "找不到已确认的计划，请核实办理结果。");
        }
        if (!sameSession(completed.userSession(), userSession)) {
            return invalidSession();
        }
        Card card = completed.card();
        if (card.notification() != Outcome.FAILED) {
            return done(card);
        }
        boolean authorized = stillAuthorized(card.plan(), completed.authorization(), userSession);
        Outcome outcome = authorized
                ? sendNotification(token, card.recipient(), simulatedOutbox.get(token).text()) : Outcome.BLOCKED;
        Card updated = new Card(card.plan(), card.travel(), card.reminders(), card.reminder(),
                outcome, authorized ? card.recipient() : null);
        completed(session).put(token, new Completed(updated, completed.authorization(), completed.userSession()));
        return done(updated);
    }

    private boolean stillAuthorized(Plan plan, UserFamilyClient.Authorization original, String userSession) {
        return familyClient.authorized(plan.familyId(), userSession).filter(original::equals).isPresent();
    }

    private static boolean sameSession(String expected, String userSession) {
        return expected == null || Objects.equals(expected, fingerprint(userSession));
    }

    private static String fingerprint(String userSession) {
        if (userSession == null) {
            return null;
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(userSession.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static Reply invalidSession() {
        return problem(State.INVALID, "用户会话已变化，请重新核对计划。");
    }

    private Outcome sendNotification(UUID token, Family recipient, String text) {
        if (recipient == null) {
            return Outcome.NOT_REQUESTED;
        }
        Delivery previous = simulatedOutbox.get(token);
        if (previous != null && previous.outcome() == Outcome.SENT) {
            return Outcome.SENT;
        }
        // The son fixture simulates a transient failure on the initial attempt.
        Outcome outcome = "儿子".equals(recipient.relation()) && previous == null ? Outcome.FAILED : Outcome.SENT;
        simulatedOutbox.put(token, new Delivery(recipient, text, outcome));
        return outcome;
    }

    private List<Event> conflictsAt(LocalDateTime appointment, Travel travel) {
        return agenda.stream()
                .filter(event -> overlaps(travel.departure(), appointment.plusMinutes(VISIT_MINUTES), event))
                .sorted(Comparator.comparing(Event::start))
                .toList();
    }

    private static boolean overlaps(LocalDateTime start, LocalDateTime end, Event event) {
        return start.isBefore(event.end()) && end.isAfter(event.start());
    }

    private List<LocalDateTime> alternatives(Plan plan, Travel travel) {
        Duration lead = Duration.between(travel.departure(), plan.appointment());
        List<LocalDateTime> options = new ArrayList<>();
        LocalDateTime candidate = plan.appointment().plusMinutes(30);
        LocalDateTime deadline = plan.appointment().toLocalDate().plusDays(7).atTime(17, 0);
        LocalDateTime now = LocalDateTime.now(clock);
        while (!candidate.isAfter(deadline) && options.size() < 3) {
            LocalDateTime start = candidate.minus(lead);
            LocalDateTime end = candidate.plusMinutes(VISIT_MINUTES);
            if (!candidate.toLocalTime().isBefore(LocalTime.of(8, 0))
                    && !end.isAfter(candidate.toLocalDate().atTime(17, 0)) && start.isAfter(now)
                    && agenda.stream().noneMatch(event -> overlaps(start, end, event))) {
                options.add(candidate);
            }
            candidate = candidate.plusMinutes(30);
        }
        return List.copyOf(options);
    }

    private static String validate(Plan plan) {
        if (plan == null || plan.hospital() == null || plan.hospital().isBlank()
                || plan.department() == null || plan.department().isBlank()
                || plan.appointment() == null || plan.origin() == null || plan.transport() == null
                || plan.hospital().length() > 80 || plan.department().length() > 80) {
            return "请填写医院、科室、复诊时间、模拟出发区域和交通方式。";
        }
        if ("无".equals(plan.recipient())) {
            if (plan.familyId() != null) {
                return "选择不通知时请清除家属。";
            }
        } else if ((!"女儿".equals(plan.recipient()) && !"儿子".equals(plan.recipient()))
                || plan.familyId() == null || plan.familyId() <= 0) {
            return "请选择一位已授权的家属，或选择不发送通知。";
        }
        if (plan.appointment().getSecond() != 0 || plan.appointment().getNano() != 0) {
            return "请将复诊时间填写到分钟。";
        }
        return null;
    }

    private static Reply done(Card card) {
        boolean failed = card.notification() == Outcome.FAILED;
        String message = switch (card.notification()) {
            case FAILED -> "日程已创建，家属通知失败，可单独重试。";
            case BLOCKED -> "日程已创建，家属授权已变化或无法核实，本次未发送通知。";
            default -> "复诊协同事项已处理。";
        };
        return new Reply(State.DONE, message,
                null, null, null, null, null, List.of(), List.of(), card,
                failed ? List.of(Action.RETRY_NOTIFICATION) : List.of());
    }

    private static Reply problem(State state, String message) {
        return new Reply(state, message, null, null, null, null, null, List.of(), List.of(),
                null, List.of(Action.ADJUST_PLAN));
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, Completed> completed(HttpSession session) {
        var entries = (Map<UUID, Completed>) session.getAttribute(COMPLETED);
        if (entries == null) {
            entries = new HashMap<>();
            session.setAttribute(COMPLETED, entries);
        }
        return entries;
    }

    private record Pending(UUID token, Plan plan, Travel travel, String notificationText,
                           UserFamilyClient.Authorization authorization, String userSession, LocalDateTime expiresAt) {}
    private record Delivery(Family recipient, String text, Outcome outcome) {}
    private record Completed(Card card, UserFamilyClient.Authorization authorization, String userSession) {}
}
