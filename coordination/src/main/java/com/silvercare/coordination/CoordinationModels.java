package com.silvercare.coordination;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class CoordinationModels {
    private CoordinationModels() {}

    public enum Origin { NORTH, CENTRAL }
    public enum Transport { WALK, BUS, CAR }
    public enum Action { ADJUST_PLAN, RETRY_NOTIFICATION }
    public enum State { REVIEW, CONFLICT, DONE, INVALID, ERROR }
    public enum Outcome { CREATED, SENT, NOT_REQUESTED, FAILED, BLOCKED }

    public record Plan(String hospital, String department, LocalDateTime appointment, Origin origin,
                       Transport transport, boolean remind, boolean accompany, String recipient, Long familyId) {}
    public record Family(String relation, String displayName, String maskedContact) {}
    public record Event(String title, LocalDateTime start, LocalDateTime end) {}
    public record Reminder(String title, LocalDateTime time) {}
    public record Travel(LocalDateTime departure, int travelMinutes, int bufferMinutes, List<String> materials) {}
    public record Card(Plan plan, Travel travel, List<Reminder> reminders, Outcome reminder,
                       Outcome notification, Family recipient) {}
    public record Reply(State state, String message, UUID token, Plan plan, Travel travel, Family recipient,
                        String notificationText, List<Event> conflicts, List<LocalDateTime> alternatives,
                        Card card, List<Action> actions) {}
    public record Confirm(UUID token) {}
}
