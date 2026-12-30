package com.silvercare.user;

import java.sql.PreparedStatement;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import static com.silvercare.user.Models.*;

@Repository
class UserStore {
    private final JdbcTemplate sql;
    UserStore(JdbcTemplate sql) { this.sql = sql; }

    String hash(String id) {
        return sql.queryForList("select password_hash from app_user where id=? and enabled", String.class, id)
            .stream().findFirst().orElse(null);
    }
    boolean active(String id) {
        return Boolean.TRUE.equals(sql.queryForObject("select exists(select 1 from app_user where id=? and enabled)", Boolean.class,id));
    }
    Profile profile(String id) {
        return sql.queryForObject("select name,phone,version from app_user where id=? and enabled",
            (rs,n) -> new Profile(rs.getString(1),mask(rs.getString(2)),rs.getLong(3)), id);
    }
    int update(String id, ProfileInput p) {
        return sql.update("""
            update app_user set name=?,phone=coalesce(?,phone),version=version+1,updated_at=current_timestamp
            where id=? and enabled and version=?""", p.name(),p.phone(),id,p.version());
    }
    private static final String MEMBERS = """
        select id,name,relation,phone,notify_allowed,version from family_member where user_id=? and not deleted
        """;
    private static final RowMapper<Member> MAP = (rs,n) -> new Member(rs.getLong(1),rs.getString(2),rs.getString(3),
        mask(rs.getString(4)),rs.getBoolean(5),rs.getLong(6));
    List<Member> list(String owner) {
        return sql.query(MEMBERS+"order by id",MAP,owner);
    }
    Optional<Member> find(String owner,long id,boolean lock) {
        return sql.query(MEMBERS+"and id=?"+(lock?" for update":""),MAP,owner,id).stream().findFirst();
    }
    long insert(String owner, MemberInput m) {
        var key = new GeneratedKeyHolder();
        sql.update(c -> {
            PreparedStatement ps=c.prepareStatement(
                "insert into family_member(user_id,name,relation,phone) values(?,?,?,?)", new String[]{"id"});
            ps.setString(1,owner); ps.setString(2,m.name()); ps.setString(3,m.relation()); ps.setString(4,m.phone());
            return ps;
        },key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }
    int change(String owner,long id,MemberInput m) {
        // 修改身份或号码后，原有授权不能转移给新联系人。
        return sql.update("""
            update family_member set name=?,relation=?,phone=coalesce(?,phone),notify_allowed=false,
              version=version+1,updated_at=current_timestamp where user_id=? and id=? and version=? and not deleted""",
            m.name(),m.relation(),m.phone(),owner,id,m.version());
    }
    int grant(String owner,long id,Grant g) {
        return sql.update("""
            update family_member set notify_allowed=?,version=version+1,updated_at=current_timestamp
            where user_id=? and id=? and version=? and not deleted""",g.allowed(),owner,id,g.version());
    }
    int remove(String owner,long id,long version) {
        return sql.update("""
            update family_member set deleted=true,name='已移除',phone=null,notify_allowed=false,
              version=version+1,updated_at=current_timestamp where user_id=? and id=? and version=? and not deleted""",
            owner,id,version);
    }
    Optional<Schedule> next(String owner,boolean lock) {
        return sql.query("""
            select id,visit_date,visit_time,accompany from care_schedule where user_id=? and active and
            (visit_date > current_date or (visit_date=current_date and visit_time>localtime))
            order by visit_date,visit_time,id limit 1
            """+(lock?" for update":""), (rs,n) -> new Schedule(rs.getLong(1),rs.getObject(2,LocalDate.class),
            rs.getObject(3,LocalTime.class),rs.getBoolean(4)),owner).stream().findFirst();
    }
    boolean sent(String owner,long family,long schedule) {
        return Boolean.TRUE.equals(sql.queryForObject("""
            select exists(select 1 from notification_receipt where user_id=? and family_id=? and schedule_id=? and status='SIMULATED')""",
            Boolean.class,owner,family,schedule));
    }
    void receipt(Pending p) {
        sql.update("""
            insert into notification_receipt(user_id,family_id,schedule_id,confirm_id,status)
            values(?,?,?,?,'SIMULATED')""",p.owner(),p.member(),p.schedule(),p.preview().token());
    }
}
