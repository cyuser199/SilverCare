package com.silvercare.appointment.repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import com.silvercare.appointment.model.Period;
import com.silvercare.appointment.model.Slot;
import com.silvercare.appointment.model.SlotStatus;

/**
 * 号源数据访问层。
 *
 * <p>余量扣减采用条件更新（{@code booked < capacity}）保证并发下不会超卖：
 * 多人同时预约最后一个号源时，数据库行锁保证只有一个事务的 UPDATE 命中 1 行，其余命中 0 行。
 */
@Repository
public class SlotRepository {

    private static final String COLUMNS =
            "id, hospital_id, department_id, slot_date, period, start_time, end_time, doctor, "
                    + "capacity, booked, status, created_at, updated_at";

    private static final RowMapper<Slot> MAPPER = (rs, i) -> new Slot(
            rs.getString("id"),
            rs.getString("hospital_id"),
            rs.getString("department_id"),
            rs.getObject("slot_date", LocalDate.class),
            Period.valueOf(rs.getString("period")),
            rs.getObject("start_time", LocalTime.class),
            rs.getObject("end_time", LocalTime.class),
            rs.getString("doctor"),
            rs.getInt("capacity"),
            rs.getInt("booked"),
            SlotStatus.valueOf(rs.getString("status")),
            rs.getObject("created_at", LocalDateTime.class),
            rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;

    public SlotRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Slot> findByQuery(String hospitalId, String departmentId, LocalDate date) {
        return jdbc.query("SELECT " + COLUMNS + " FROM slot WHERE hospital_id = ? AND department_id = ? AND slot_date = ? "
                + "ORDER BY start_time, id", MAPPER, hospitalId, departmentId, date);
    }

    public Optional<Slot> findById(String id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM slot WHERE id = ?", MAPPER, id).stream().findFirst();
    }

    /** 查询日期区间内仍有余量的号源（排除指定号源）。 */
    public List<Slot> findAvailableBetween(String hospitalId, String departmentId, LocalDate from, LocalDate to,
                                           String excludeSlotId) {
        String exclude = excludeSlotId == null ? "" : excludeSlotId;
        return jdbc.query("SELECT " + COLUMNS + " FROM slot WHERE hospital_id = ? AND department_id = ? "
                        + "AND slot_date BETWEEN ? AND ? AND status = 'OPEN' AND booked < capacity AND id <> ? "
                        + "ORDER BY slot_date, start_time, id",
                MAPPER, hospitalId, departmentId, from, to, exclude);
    }

    /** 查询日期区间内最早一个有号日期，没有返回 {@code null}。 */
    public LocalDate findNextAvailableDate(String hospitalId, String departmentId, LocalDate from, LocalDate to) {
        return jdbc.queryForObject(
                "SELECT MIN(slot_date) FROM slot WHERE hospital_id = ? AND department_id = ? "
                        + "AND slot_date BETWEEN ? AND ? AND status = 'OPEN' AND booked < capacity",
                LocalDate.class, hospitalId, departmentId, from, to);
    }

    /**
     * 原子扣减一个号源余量：仅当号源开放且仍有余量时 booked + 1。
     *
     * @return 受影响行数：1 表示扣减成功，0 表示已满或已停诊（并发失败）
     */
    public int tryReserve(String slotId, LocalDateTime now) {
        return jdbc.update("UPDATE slot SET booked = booked + 1, updated_at = ? "
                + "WHERE id = ? AND status = 'OPEN' AND booked < capacity", now, slotId);
    }

    /** 释放一个号源余量（booked - 1，下限为 0）。 */
    public int release(String slotId, LocalDateTime now) {
        return jdbc.update("UPDATE slot SET booked = CASE WHEN booked > 0 THEN booked - 1 ELSE 0 END, updated_at = ? "
                + "WHERE id = ?", now, slotId);
    }

    public void insert(Slot s, LocalDateTime now) {
        jdbc.update("INSERT INTO slot (id, hospital_id, department_id, slot_date, period, start_time, end_time, doctor, "
                        + "capacity, booked, status, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                s.id(), s.hospitalId(), s.departmentId(), s.slotDate(), s.period().name(), s.startTime(), s.endTime(),
                s.doctor(), s.capacity(), s.booked(), s.status().name(), now, now);
    }

    public int count() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM slot", Integer.class);
        return n == null ? 0 : n;
    }

    public void deleteAll() {
        jdbc.update("DELETE FROM slot");
    }
}
