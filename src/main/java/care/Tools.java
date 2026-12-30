package care;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;

interface Tools {
    record Plan(String hospital, String department, LocalDate date, boolean flexible,
                boolean accompany, boolean remind, String recipient) {}
    record Card(Plan plan, String time, String departure, List<String> materials,
                String booking, String reminder, String notification) {}

    boolean available(Plan plan);
    boolean conflict(LocalDate day);
    String departure(Plan plan);
    Card execute(Plan plan, UUID confirmation);
}

// Demo only. No external account, calendar or hospital is modified.
@Component
class DemoTools implements Tools {
    public boolean available(Plan plan) {
        return plan.date().getDayOfWeek() != DayOfWeek.SUNDAY;
    }

    public boolean conflict(LocalDate day) {
        return day.getDayOfWeek() == DayOfWeek.WEDNESDAY;
    }

    public String departure(Plan plan) {
        return LocalTime.of(9, 0).minusMinutes(60).toString();
    }

    public Card execute(Plan plan, UUID confirmation) {
        return new Card(plan, "09:00", departure(plan), List.of("身份证","就诊卡","既往病历"),
            "模拟预约成功", plan.remind() ? "模拟提醒已创建" : "未创建",
            plan.recipient().equals("无") ? "未通知" : "模拟通知已发送给" + plan.recipient());
    }
}
