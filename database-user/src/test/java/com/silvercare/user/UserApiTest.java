package com.silvercare.user;

import com.fasterxml.jackson.databind.*;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(printOnlyOnFailure=false,print=org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint.NONE)
@Transactional
class UserApiTest {
    static final String ROOT="/api/v1", FAMILY=ROOT+"/family", ME=ROOT+"/me", LOGIN=ROOT+"/session";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired FamilyAccess access;
    private MvcResult call(MockHttpSession session,MockHttpServletRequestBuilder req,Object body,int expected) throws Exception {
        if(session!=null)req.session(session);
        if(body!=null)req.contentType("application/json").content(json.writeValueAsBytes(body));
        return mvc.perform(req.header("X-SilverCare","1")).andExpect(status().is(expected)).andReturn();
    }
    private MockHttpSession login(int i) throws Exception {
        return (MockHttpSession)call(null,post(LOGIN),Map.of("account","u_demo_00"+i,"password","Demo-00"+i+"!"),200).getRequest().getSession(false);
    }
    private JsonNode read(MvcResult r) throws Exception {return json.readTree(r.getResponse().getContentAsByteArray());}
    private String preview(MockHttpSession s) throws Exception {
        return read(call(s,post(FAMILY+"/1/preview"),null,200)).get("token").asText();
    }
    private void confirm(MockHttpSession s,String token,int expected) throws Exception {
        call(s,post(ROOT+"/confirm"),Map.of("token",token),expected);
    }
    private int receipts(){return db.queryForObject("select count(*) from notification_receipt",Integer.class);}
    @Test void TC51_session() throws Exception {
        var a=login(1);assertFalse(a.isInvalid());
        call(a,get(ME),null,200);call(a,delete(LOGIN),null,204);assertTrue(a.isInvalid());call(null,get(ME),null,401);
    }
    @Test void TC52_denied() throws Exception {
        call(null,post(LOGIN),Map.of("account","u_demo_001","password","wrong"),401);
        call(null,post(LOGIN),Map.of("account","u_demo_004","password","Demo-004!"),401);
        call(null,get(FAMILY),null,401);mvc.perform(delete(LOGIN)).andExpect(status().isForbidden());
    }
    @Test void TC53_profile() throws Exception {
        var a=login(1);var result=read(call(a,put(ME),Map.of("name","测试甲","version",0),200));
        assertEquals("测试甲",result.get("name").asText());assertEquals("138****0001",result.get("phone").asText());
        assertFalse(result.has("passwordHash"));assertEquals(1,result.get("version").asLong());
    }
    @Test void TC54_validation() throws Exception {
        var a=login(1);
        for(var bad: new Object[]{Map.of("name"," ","version",0),Map.of("name","甲乙","phone","123","version",0),
             Map.of("name","甲乙","userId","u_demo_002","version",0),Map.of("name","甲乙","version",-1)})
            call(a,put(ME),bad,400);
        call(a,put(ME),Map.of("name","甲乙","version",1),409);
        assertEquals(0,read(call(a,get(ME),null,200)).get("version").asLong());
    }
    @Test void TC55_lifecycle() throws Exception {
        var a=login(3);assertTrue(read(call(a,get(FAMILY),null,200)).isEmpty());
        var m=read(call(a,post(FAMILY),Map.of("name","模拟甲","relation","女儿","phone","13900000031"),201));
        assertFalse(m.get("allowed").asBoolean());String path=FAMILY+"/"+m.get("id").asLong();
        var edited=read(call(a,put(path),Map.of("name","模拟乙","relation","儿子","version",0),200));
        assertEquals("模拟乙",edited.get("name").asText());assertEquals("139****0031",edited.get("phone").asText());
        call(a,delete(path+"?version=1"),null,204);call(a,get(path),null,404);
        assertTrue(read(call(a,get(FAMILY),null,200)).isEmpty());
    }
    @Test void TC56_malformedAndDuplicate() throws Exception {
        var a=login(1);
        for(var bad:new Object[]{Map.of("name","家属","relation","外人","phone","13900000011"),
            Map.of("name","家属","relation","女儿"),Map.of("name","家属","relation","女儿","phone","13900000041","allowed",true),
            Map.of("name","家属","relation","女儿","phone","13900000041","userId","u_demo_002")})call(a,post(FAMILY),bad,400);
        call(a,post(FAMILY),Map.of("name","家属","relation","女儿","phone","13900000011"),409);
        assertEquals(2,read(call(a,get(FAMILY),null,200)).size());
    }
    @Test void TC57_isolation() throws Exception {
        var b=login(2);String path=FAMILY+"/1";
        var before=read(call(b,get(FAMILY),null,200));assertEquals(1,before.size());assertEquals(3,before.get(0).get("id").asInt());
        call(b,get(path),null,404);call(b,put(path),Map.of("name","越权","relation","女儿","version",0),404);
        call(b,put(path+"/permission"),Map.of("allowed",false,"version",0),404);
        call(b,delete(path+"?version=0"),null,404);call(b,post(path+"/preview"),null,404);
        assertFalse(access.mayNotify("u_demo_002",1));assertTrue(access.mayNotify("u_demo_001",1));
        assertEquals(0,read(call(login(1),get(path),null,200)).get("version").asLong());
    }
    @Test void TC58_authorizeAndRevoke() throws Exception {
        var a=login(1);String p=FAMILY+"/2/permission";
        call(a,put(p),Map.of("allowed",true,"version",0),200);assertTrue(access.mayNotify("u_demo_001",2));
        call(a,put(p),Map.of("allowed",false,"version",1),200);assertFalse(access.mayNotify("u_demo_001",2));
    }
    @Test void TC59_revokedAfterPreview() throws Exception {
        var a=login(1);call(a,post(FAMILY+"/2/preview"),null,403);var token=preview(a);
        call(a,put(FAMILY+"/1/permission"),Map.of("allowed",false,"version",0),200);
        confirm(a,token,403);assertEquals(0,receipts());
    }
    @Test void TC60_notification() throws Exception {
        var a=login(1);var v=read(call(a,post(FAMILY+"/1/preview"),null,200));
        assertTrue(v.get("recipient").asText().contains("139****0011"));assertTrue(v.get("message").asText().contains("09:30"));
        assertEquals(0,receipts());String t=v.get("token").asText();confirm(a,t,200);confirm(a,t,409);
        call(a,post(FAMILY+"/1/preview"),null,409);assertEquals(1,receipts());
    }
    @Test void TC61_cancelCrossSession() throws Exception {
        var a=login(1);String t=preview(a);confirm(login(1),t,409);confirm(login(2),t,409);
        call(a,delete(ROOT+"/preview"),null,204);confirm(a,t,409);assertEquals(0,receipts());
    }
    @Test void TC62_stale() throws Exception {
        var a=login(1);String t=preview(a);db.update("update care_schedule set visit_time='11:00' where id=1");
        confirm(a,t,409);t=preview(a);
        call(a,put(FAMILY+"/1"),Map.of("name","新联系人","relation","女儿","version",0),200);
        assertFalse(access.mayNotify("u_demo_001",1));confirm(a,t,403);assertEquals(0,receipts());
    }
    @Test void TC63_fixture() {
        assertEquals(4,db.queryForObject("select count(*) from app_user",Integer.class));
        assertEquals(3,db.queryForObject("select count(*) from care_material",Integer.class));
        assertEquals(2,db.queryForObject("select count(*) from care_schedule where active",Integer.class));
    }
    @Test void TC64_databaseBoundary() {
        assertThrows(DataIntegrityViolationException.class,()->db.update("""
            insert into notification_receipt(user_id,family_id,schedule_id,confirm_id,status)
            values('u_demo_001',3,1,random_uuid(),'SIMULATED')"""));
        assertEquals(0,receipts());
    }
    @Test void TC65_staleVersion() throws Exception {
        var a=login(1);var b=login(1);String p=FAMILY+"/1/permission";
        call(a,put(p),Map.of("allowed",false,"version",0),200);
        call(b,put(p),Map.of("allowed",true,"version",0),409);call(b,delete(FAMILY+"/1?version=0"),null,409);
        assertFalse(access.mayNotify("u_demo_001",1));
    }
    @Test void failedPreviewInvalidatesPreviousConfirmation() throws Exception {
        var a=login(1); String token=preview(a);
        call(a,post(FAMILY+"/2/preview"),null,403);
        confirm(a,token,409); assertEquals(0,receipts());
        String fresh=preview(a); confirm(a,fresh,200); assertEquals(1,receipts());
    }
    @Test void newPreviewReplacesPreviousConfirmation() throws Exception {
        var a=login(1); String old=preview(a); String fresh=preview(a);
        assertNotEquals(old,fresh); confirm(a,old,409);
        confirm(a,fresh,200); assertEquals(1,receipts());
    }
    @Test void logoutWithoutSessionDoesNotCreateOne() throws Exception {
        var result=call(null,delete(LOGIN),null,204);
        assertNull(result.getRequest().getSession(false));
    }

}
