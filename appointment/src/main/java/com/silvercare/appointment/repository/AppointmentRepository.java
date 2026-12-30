package com.silvercare.appointment.repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import com.silvercare.appointment.model.Appointment;
import com.silvercare.appointment.model.AppointmentStatus;
import com.silvercare.appointment.model.Period;

/**
 * 预约单数据访问层（查询联表带出医院 / 科室名称）。
 */
@Repository
public class AppointmentRepository {

    private static final String SELECT =
            "SELECT a.*, h.name AS hospital_name, d.name AS department_name "
                    + "FROM appointment a "
                    + "JOIN hospital h ON h.id = a.hospital_id "
                    + "JOIN department d ON d.id = a.department_id ";

    private static final RowMapper<Appointment> MAPPER = (rs, i) -> new Appointment(
            rs.getLong("id"),
            rs.getString("appointment_no"),
            rs.getString("user_id"),
            rs.getString("patient_name"),
            rs.getString("phone"),
            rs.getString("hospital_id"),
            rs.getString("hospital_name"),
            rs.getString("department_id"),
            rs.getString("department_name"),
            rs.getString("slot_id"),
            rs.getObject("appointment_date", LocalDate.class),
            Period.valueOf(rs.getString("period")),
            rs.getObject("start_time", LocalTime.class),
            rs.getObject("end_time", LocalTime.class),
            rs.getString("doctor"),
            rs.getString("location"),
            AppointmentStatus.valueOf(rs.getString("status")),
            rs.getString("confirm_id"),
            rs.getInt("reschedule_count"),
            rs.getString("remark"),
            rs.getString("cancel_reason"),
            rs.getObject("cancelled_at", LocalDateTime.class),
            rs.getObject("created_at", LocalDateTime.class),
            rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;

    public AppointmentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 新增预约单，返回自增主键 id。 */
    public long insert(Appointment a) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO appointment (appointment_no, user_id, patient_name, phone, hospital_id, department_id, "
                            + "slot_id, appointment_date, period, start_time, end_time, doctor, location, status, "
                            + "confirm_id, reschedule_count, remark, created_at, updated_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, a.appointmentNo());
            ps.setString(2, a.userId());
            ps.setString(3, a.patientName());
            ps.setString(4, a.phone());
            ps.setString(5, a.hospitalId());
            ps.setString(6, a.departmentId());
            ps.setString(7, a.slotId());
            ps.setObject(8, a.appointmentDate());
            ps.setString(9, a.period().name());
            ps.setObject(10, a.startTime());
            ps.setObject(11, a.endTime());
            ps.setString(12, a.doctor());
            ps.setString(13, a.location());
            ps.setString(14, a.status().name());
            ps.setString(15, a.confirmId());
            ps.setInt(16, a.rescheduleCount());
            ps.setString(17, a.remark());
            ps.setObject(18, a.createdAt());
            ps.setObject(19, a.updatedAt());
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        return key == null ? 0L : key.longValue();
    }

    public Optional<Appointment> findByNo(String appointmentNo) {
        return jdbc.query(SELECT + "WHERE a.appointment_no = ?", MAPPER, appointmentNo).stream().findFirst();
    }

    public Optional<Appointment> findByConfirmId(String confirmId) {
        return jdbc.query(SELECT + "WHERE a.confirm_id = ?", MAPPER, confirmId).stream().findFirst();
    }

    /** 查询全部预约单（演示 / 管理端使用）。 */
    public List<Appointment> findAll() {
        return jdbc.query(SELECT + "ORDER BY a.created_at DESC, a.id DESC", MAPPER);
    }

    public List<Appointment> findAllByStatus(AppointmentStatus status) {
        return jdbc.query(SELECT + "WHERE a.status = ? ORDER BY a.created_at DESC, a.id DESC", MAPPER, status.name());
    }

    /** 按就诊人查询；{@code status} 为 null 时不过滤状态。 */
    public List<Appointment> findByUser(String userId, AppointmentStatus status) {
        if (status == null) {
            return jdbc.query(SELECT + "WHERE a.user_id = ? ORDER BY a.created_at DESC, a.id DESC", MAPPER, userId);
        }
        return jdbc.query(SELECT + "WHERE a.user_id = ? AND a.status = ? ORDER BY a.created_at DESC, a.id DESC",
                MAPPER, userId, status.name());
    }

    /**
     * 重复预约判定：同一就诊人、同一医院、同一科室、同一日期是否已有“已预约”状态的预约单。
     *
     * @param excludeAppointmentId 改期时排除当前预约单自身
     */
    public Optional<Appointment> findActiveDuplicate(String userId, String hospitalId, String departmentId,
                                                     LocalDate date, Long excludeAppointmentId) {
        long exclude = excludeAppointmentId == null ? -1L : excludeAppointmentId;
        return jdbc.query(SELECT + "WHERE a.user_id = ? AND a.hospital_id = ? AND a.department_id = ? "
                        + "AND a.appointment_date = ? AND a.status = 'CONFIRMED' AND a.id <> ?",
                MAPPER, userId, hospitalId, departmentId, date, exclude).stream().findFirst();
    }

    /** 同一就诊人当前有效（已预约）的预约单数量。 */
    public int countActiveByUser(String userId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM appointment WHERE user_id = ? AND status = 'CONFIRMED'", Integer.class, userId);
        return n == null ? 0 : n;
    }

    /**
     * 改期：更新预约单的号源快照与改期次数。
     *
     * <p>条件更新（仅当预约单仍为 {@code CONFIRMED} 且仍指向原号源）作为 CAS 乐观锁：
     * 同一预约单被并发改期/取消时，只有一个事务能命中 1 行，其余返回 0 并回滚已预占的新号源。
     */
    public int updateReschedule(long id, String slotId, LocalDate date, Period period, LocalTime startTime,
                                LocalTime endTime, String doctor, String location, String expectedSlotId,
                                LocalDateTime now) {
        return jdbc.update("UPDATE appointment SET slot_id = ?, appointment_date = ?, period = ?, start_time = ?, "
                        + "end_time = ?, doctor = ?, location = ?, reschedule_count = reschedule_count + 1, updated_at = ? "
                        + "WHERE id = ? AND status = 'CONFIRMED' AND slot_id = ?",
                slotId, date, period.name(), startTime, endTime, doctor, location, now, id, expectedSlotId);
    }

    /**
     * 取消：更新状态与取消信息。
     *
     * <p>条件更新（仅当预约单仍为 {@code CONFIRMED} 且仍指向读取时的号源）保证并发取消或“改期 + 取消”同时发生时，
     * 只有一次状态迁移能成功，调用方据此只释放一次号源。
     */
    public int updateCancel(long id, String reason, String expectedSlotId, LocalDateTime now) {
        return jdbc.update("UPDATE appointment SET status = 'CANCELLED', cancel_reason = ?, cancelled_at = ?, updated_at = ? "
                        + "WHERE id = ? AND status = 'CONFIRMED' AND slot_id = ?",
                reason, now, now, id, expectedSlotId);
    }

    public int count() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM appointment", Integer.class);
        return n == null ? 0 : n;
    }

    public int countActive() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM appointment WHERE status = 'CONFIRMED'", Integer.class);
        return n == null ? 0 : n;
    }

    public int countBySlot(String slotId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM appointment WHERE slot_id = ?", Integer.class, slotId);
        return n == null ? 0 : n;
    }

    public void deleteAll() {
        jdbc.update("DELETE FROM appointment");
    }
}
