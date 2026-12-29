package com.silvercare.appointment.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import com.silvercare.appointment.model.Hospital;

/** 医院数据访问层。 */
@Repository
public class HospitalRepository {

    private static final String COLUMNS =
            "id, name, alias, level, address, phone, intro, created_at, updated_at";

    private static final RowMapper<Hospital> MAPPER = (rs, i) -> new Hospital(
            rs.getString("id"),
            rs.getString("name"),
            rs.getString("alias"),
            rs.getString("level"),
            rs.getString("address"),
            rs.getString("phone"),
            rs.getString("intro"),
            rs.getObject("created_at", LocalDateTime.class),
            rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;

    public HospitalRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Hospital> findAll() {
        return jdbc.query("SELECT " + COLUMNS + " FROM hospital ORDER BY id", MAPPER);
    }

    public Optional<Hospital> findById(String id) {
        List<Hospital> list = jdbc.query("SELECT " + COLUMNS + " FROM hospital WHERE id = ?", MAPPER, id);
        return list.stream().findFirst();
    }

    public void insert(Hospital h, LocalDateTime now) {
        jdbc.update("INSERT INTO hospital (id, name, alias, level, address, phone, intro, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                h.id(), h.name(), h.alias(), h.level(), h.address(), h.phone(), h.intro(), now, now);
    }

    public int count() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM hospital", Integer.class);
        return n == null ? 0 : n;
    }

    public void deleteAll() {
        jdbc.update("DELETE FROM hospital");
    }
}
