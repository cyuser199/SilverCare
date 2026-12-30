package com.silvercare.appointment.repository;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import com.silvercare.appointment.model.AppointmentEvent;

/** 预约单操作轨迹数据访问层。 */
@Repository
public class AppointmentEventRepository {

    private static final RowMapper<AppointmentEvent> MAPPER = (rs, i) -> new AppointmentEvent(
            rs.getLong("id"),
            rs.getLong("appointment_id"),
            rs.getString("action"),
            rs.getString("from_slot_id"),
            rs.getString("to_slot_id"),
            rs.getString("detail"),
            rs.getObject("created_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;

    public AppointmentEventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(long appointmentId, String action, String fromSlotId, String toSlotId, String detail,
                       LocalDateTime now) {
        jdbc.update("INSERT INTO appointment_event (appointment_id, action, from_slot_id, to_slot_id, detail, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?)", appointmentId, action, fromSlotId, toSlotId, detail, now);
    }

    public List<AppointmentEvent> findByAppointmentId(long appointmentId) {
        return jdbc.query("SELECT * FROM appointment_event WHERE appointment_id = ? ORDER BY id", MAPPER, appointmentId);
    }

    public void deleteAll() {
        jdbc.update("DELETE FROM appointment_event");
    }
}
