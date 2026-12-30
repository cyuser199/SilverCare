package com.silvercare.user;

import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static com.silvercare.user.Models.*;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional
class UserService implements FamilyAccess {
    private final UserStore db;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final String dummy = encoder.encode(UUID.randomUUID().toString());
    UserService(UserStore db) { this.db=db; }
    static ResponseStatusException error(HttpStatus code,String text) {
        return new ResponseStatusException(code,text);
    }
    void login(Login login) {
        String hash=db.hash(login.account());
        if (!encoder.matches(login.password(),hash==null?dummy:hash) || hash==null)
            throw error(UNAUTHORIZED,"账号或密码不正确，请核对后重试。");
    }
    String owner(String id) {
        if (id==null || !db.active(id)) throw error(UNAUTHORIZED,"请先登录模拟账号。");
        return id;
    }
    Profile profile(String owner) { return db.profile(owner); }
    Profile save(String owner,ProfileInput input) {
        check(db.update(owner,input)); return db.profile(owner);
    }
    List<Member> list(String owner) { return db.list(owner); }
    Member get(String owner,long id) {
        return db.find(owner,id,false).orElseThrow(UserService::missing);
    }
    private static ResponseStatusException missing() { return error(NOT_FOUND,"该家属不存在或不可访问，请刷新列表。"); }
    private static void check(int count) {
        if(count!=1) throw error(CONFLICT,"资料已变更，请刷新后重新核对。");
    }
    Member add(String owner,MemberInput m) {
        if(m.phone()==null || m.version()!=null) throw error(BAD_REQUEST,"请为新家属填写手机号，不要指定版本。");
        return get(owner,db.insert(owner,m));
    }
    Member edit(String owner,long id,MemberInput m) {
        get(owner,id);
        if(m.version()==null) throw error(BAD_REQUEST,"请刷新后再修改。");
        check(db.change(owner,id,m)); return get(owner,id);
    }
    Member grant(String owner,long id,Grant g) {
        get(owner,id); check(db.grant(owner,id,g)); return get(owner,id);
    }
    void remove(String owner,long id,long version) {
        get(owner,id); check(db.remove(owner,id,version));
    }
    public boolean mayNotify(String owner,long familyId) {
        return db.active(owner) && db.find(owner,familyId,false).map(Member::allowed).orElse(false);
    }
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy年M月d日 EEEE",Locale.CHINA);
    private Pending build(String owner,long id,String token,boolean lock) {
        Member m=db.find(owner,id,lock).orElseThrow(UserService::missing);
        if(!m.allowed()) throw error(FORBIDDEN,"您尚未允许向这位家属发送通知。");
        Schedule s=db.next(owner,lock).orElseThrow(() -> error(CONFLICT,"您还没有复诊安排。"));
        if(db.sent(owner,id,s.id())) throw error(CONFLICT,"本次复诊已模拟通知该家属，无需重复办理。");
        String text="您的家人将于"+s.date().format(DAY)+" "+s.time()+"（北京时间）复诊。"
            +(s.accompany()?"需要您陪同，请提前联系。":"本次不需要陪同。");
        Preview preview=new Preview(token,m.relation()+" · "+m.name()+"（"+m.phone()+"）",text,s.accompany());
        return new Pending(owner,id,m.version(),s.id(),preview,System.currentTimeMillis()+300000);
    }
    Pending preview(String owner,long id) { return build(owner,id,UUID.randomUUID().toString(),false); }
    void confirm(String owner,Pending p) {
        if(!owner.equals(p.owner()) || p.expires()<=System.currentTimeMillis()) throw expired();
        Pending current=build(owner,p.member(),p.preview().token(),true);
        if(current.version()!=p.version() || current.schedule()!=p.schedule() || !current.preview().equals(p.preview())) throw expired();
        db.receipt(p);
    }
    static ResponseStatusException expired() { return error(CONFLICT,"本次核对已失效，请重新查看通知内容。"); }
}
