package care;

import java.time.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AgentTest {
    final Clock clock = Clock.fixed(Instant.parse("2027-01-04T01:00:00Z"), ZoneOffset.UTC);
    final String full = "市一医院心内科，明天，接受其他日期，需要陪同，需要提醒，通知女儿";
    int calls;
    Agent agent = new Agent(new DemoTools() {
        public Card execute(Plan p, java.util.UUID id) {
            calls++;
            return super.execute(p,id);
        }
    },clock);
    Agent.Reply send(String s) { return agent.turn(new Agent.Turn(s,null)); }
    Agent.Reply confirm(Agent.Reply r) { return agent.turn(new Agent.Turn(null,r.token())); }

    @Test void walkthrough() {
        for (String s : new String[]{"我想下周二复诊","中心医院","眼科","是","不需要","需要"})
            assertEquals("ASK",send(s).state());
        var r = send("不通知");
        assertEquals("REVIEW",r.state());
        assertEquals("2027-01-12",r.plan().date().toString());
        assertEquals(0,calls);
        assertEquals("未通知",confirm(r).card().notification());
        confirm(r);
        assertEquals(1,calls);
    }
    @Test void modification() {
        var old = send(full);
        var updated = send("改到中心医院，不提醒，不通知");
        assertEquals("INVALID",confirm(old).state());
        assertEquals(0,calls);
        var result = confirm(updated).card();
        assertEquals("中心医院",result.plan().hospital());
        assertEquals("未创建",result.reminder());
    }
    @Test void cancel() {
        var old = send(full);
        assertEquals("CANCELLED",send("取消").state());
        assertEquals("INVALID",confirm(old).state());
        assertEquals(0,calls);
    }
    @Test void noSlot() {
        assertTrue(send(full.replace("明天","2027-01-10")).message().contains("没有号源"));
        assertEquals("REVIEW",send("明天").state());
    }
    @Test void conflict() {
        assertTrue(send(full.replace("明天","后天")).message().contains("冲突"));
    }
    @Test void invalidDate() {
        assertEquals("ASK",send(full.replace("明天","2027-02-30")).state());
        assertEquals("ASK",send("2026-12-01").state());
    }
    @Test void emergency() {
        var old = send(full);
        assertEquals("STOP",send("呼吸困难").state());
        assertEquals("STOP",confirm(old).state());
        assertEquals(0,calls);
    }
    @Test void boundary() {
        var old = send(full);
        assertEquals("BOUNDARY",send("吃什么药").state());
        assertEquals("INVALID",confirm(old).state());
    }
    @Test void failure() {
        agent = new Agent(new DemoTools(){
            public boolean available(Plan p) { throw new IllegalStateException(); }
        },clock);
        assertEquals("ERROR",send(full).state());
    }
}
