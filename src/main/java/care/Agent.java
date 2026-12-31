package care;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.regex.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.annotation.SessionScope;
import static care.Tools.*;

@RestController
@SessionScope
public class Agent {
    record Turn(String text, UUID confirm) {}
    record Reply(String state, String message, Plan plan, UUID token, Card card) {}

    private final Tools tools;
    private final Clock clock;
    private final String[] answers = new String[7];
    private UUID token;
    private Card card;
    // A new conversation clears the draft, not completed visits in this session.
    private final NavigableMap<LocalDate, Card> visits = new TreeMap<>();

    @GetMapping("/api/agent/schedule")
    public synchronized List<Card> schedule() {
        return List.copyOf(visits.values());
    }

    private boolean occupied(LocalDate day) {
        return visits.containsKey(day) || tools.conflict(day);
    }

    private String nextOption(Plan plan) {
        for (int offset = 1; offset <= 7; offset++) {
            LocalDate day = plan.date().plusDays(offset);
            Plan option = new Plan(plan.hospital(), plan.department(), day, plan.flexible(),
                    plan.accompany(), plan.remind(), plan.recipient());
            if (!occupied(day) && tools.available(option)) return "可改选 " + day + "。";
        }
        return "随后七天也没有可用时段。";
    }
    private int pending;
    private boolean stopped;

    @org.springframework.beans.factory.annotation.Autowired
    Agent(Tools tools) { this(tools, Clock.system(ZoneId.of("Asia/Shanghai"))); }
    Agent(Tools tools, Clock clock) { this.tools = tools; this.clock = clock; }

    private static final String[] QUESTIONS = {
        "您去哪家医院？可选市一医院或中心医院。",
        "您要去哪个科室？可选心内科、内科或眼科。",
        "哪天去复诊？请说下周几，或输入年-月-日，例如 2027-01-05。",
        "如果当天没号，您接受其他日期吗？",
        "您需要家属陪同吗？",
        "您需要复诊和出发提醒吗？",
        "要通知哪位家属？可选女儿、儿子或不通知。"
    };

    private Reply say(String state, String msg) {
        return new Reply(state, msg, null, null, null);
    }

    private Reply ask(int field, String reason) {
        pending = field;
        answers[field] = null;
        return say("ASK", reason + QUESTIONS[field]);
    }

    private void reset() {
        Arrays.fill(answers, null);
        token = null;
        pending = 0;
        stopped = false;
        card = null;
    }

    private static String match(String pattern, String text) {
        Matcher m = Pattern.compile(pattern).matcher(text);
        return m.find() ? m.group() : null;
    }

    private void extract(String text, LocalDate today) {
        String h = match("市一医院|中心医院", text);
        String d = match("心内科|内科|眼科", text);
        if (h != null || text.contains("医院")) answers[0] = h;
        if (d != null || text.contains("科")) answers[1] = d;
        String date = match("[0-9]{4}-[0-9]{2}-[0-9]{2}|下周[一二三四五六日天]|明天|后天", text);
        if (date != null) {
            if (date.startsWith("下周")) {
                int offset = "一二三四五六日".indexOf(date.replace('天','日').charAt(2));
                answers[2] = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusDays(offset).toString();
            } else if (date.endsWith("天")) {
                answers[2] = today.plusDays(date.equals("明天") ? 1 : 2).toString();
            } else answers[2] = date;
        }
        if (pending >= 3 && pending <= 5) {
            if (text.matches("是|好|可以|接受|需要|要|好的|是的")) answers[pending] = "是";
            if (text.matches("否|不|不行|不可以|不接受|不需要|不要|不用")) answers[pending] = "否";
        }
        for (String part : text.replace("但", "，").split("[，。；,、 ]+")) {
            boolean no = part.matches(".*(不用|不要|无需|不需要|不接受|不想|不提醒|不通知|不陪同).*");
            if (part.contains("接受其他日期")) answers[3] = no ? "否" : "是";
            if (part.contains("陪同")) answers[4] = no ? "否" : "是";
            if (part.contains("提醒")) answers[5] = no ? "否" : "是";
            if (part.contains("通知") || part.contains("告诉") || part.matches("女儿|儿子")) {
                answers[6] = no ? "无" : match("女儿|儿子", part);
            }
        }
        if (pending == 6 && text.matches("否|不需要|不用|无")) answers[6] = "无";
    }

    @PostMapping("/api/agent")
    public synchronized Reply turn(@RequestBody Turn request) {
        String text = Objects.toString(request.text(), "").strip();
        LocalDate today = LocalDate.now(clock);
        if (match("呼吸困难|喘不上气|胸痛|胸口疼|昏迷|意识不清|大出血|晕倒", text) != null) {
            token = null;
            stopped = true;
            return say("STOP", "请立即联系当地急救服务或寻求身边人员帮助。普通预约已暂停。");
        }
        if (match("诊断|吃什么药|吃几片|用药|剂量|加药|减药|解读|什么病|开药", text) != null) {
            token = null;
            return say("BOUNDARY", "我只协助办理复诊事项。诊断、用药和检查结果请咨询医生。");
        }
        if (text.equals("重新开始")) {
            reset();
            return ask(0, "已开启新的模拟流程。");
        }
        if (stopped) return say("STOP", "普通预约已暂停，请及时寻求线下帮助。");
        if (card != null) return new Reply("DONE","本次模拟已完成，请勿重复提交。",card.plan(),null,card);
        if (text.matches("取消|取消办理|全部取消|不办了")) {
            reset();
            return say("CANCELLED","已取消本次计划，未执行预约、提醒或通知。");
        }
        if (text.equals("修改计划") && request.confirm() == null) {
            token = null;
            return say("EDIT", "请告诉我想改哪一项，例如“改到下周四”或“不通知”。");
        }
        if (request.confirm() != null) {
            if (!text.isEmpty() || !request.confirm().equals(token))
                return say("INVALID","确认已失效，请重新查看计划。");
        } else {
            token = null;
            extract(text, today);
        }
        for (int i=0; i<answers.length; i++)
            if (answers[i] == null) return ask(i, "");
        LocalDate day;
        try { day = LocalDate.parse(answers[2]); }
        catch (DateTimeException e) { return ask(2,"日期无效。"); }
        if (!day.isAfter(today)) return ask(2,"请选择明天或之后的日期。");
        Plan plan = new Plan(answers[0],answers[1],day,"是".equals(answers[3]),
                "是".equals(answers[4]),"是".equals(answers[5]),answers[6]);
        try {
            boolean available = tools.available(plan);
            if (!available || occupied(day)) {
                token = null;
                String reason = available ? "当天已有日程冲突。" : "当天没有号源。";
                if (plan.flexible()) reason += nextOption(plan);
                return ask(2, reason);
            }
            if (request.confirm() != null) {
                token = null;
                card = tools.execute(plan, request.confirm());
                visits.put(day, card);
                return new Reply("DONE","模拟办理完成。",plan,null,card);
            }
            String summary = "将模拟预约" + plan.hospital() + plan.department() + "，" + day
                + " 09:00。建议 " + tools.departure(plan) + " 出发。"
                + (plan.accompany() ? "需要" : "无需") + "家属陪同。"
                + (plan.remind() ? "创建复诊及出发提醒。" : "不创建提醒。")
                + (plan.recipient().equals("无") ? "不通知家属。" : "向" + plan.recipient() + "发送时间与陪同需求。")
                + "请核对后确认，也可修改或取消。";
            token = UUID.randomUUID();
            return new Reply("REVIEW",summary,plan,token,null);
        } catch (IllegalStateException e) {
            token = null;
            return say("ERROR","模拟工具暂不可用，请重新查看计划或取消。");
        }
    }
}
