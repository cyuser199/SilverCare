package com.silvercare.appointment.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import com.silvercare.appointment.model.Department;

/** 科室数据访问层。 */
@Repository
public class DepartmentRepository {

    private static final String COLUMNS =
            "id, hospital_id, name, alias, location, description, created_at, updated_at";

    private static final RowMapper<Department> MAPPER = (rs, i) -> new Department(
            rs.getString("id"),
            rs.getString("hospital_id"),
            rs.getString("name"),
            rs.getString("alias"),
            rs.getString("location"),
            rs.getString("description"),
            rs.getObject("created_at", LocalDateTime.class),
            rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;

    public DepartmentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Department> findAll() {
        return jdbc.query("SELECT " + COLUMNS + " FROM department ORDER BY id", MAPPER);
    }

    public List<Department> findByHospitalId(String hospitalId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM department WHERE hospital_id = ? ORDER BY id", MAPPER, hospitalId);
    }

    public Optional<Department> findById(String id) {
        List<Department> list = jdbc.query("SELECT " + COLUMNS + " FROM department WHERE id = ?", MAPPER, id);
        return list.stream().findFirst();
    }

    public void insert(Department d, LocalDateTime now) {
        jdbc.update("INSERT INTO department (id, hospital_id, name, alias, location, description, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                d.id(), d.hospitalId(), d.name(), d.alias(), d.location(), d.description(), now, now);
    }

    public int count() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM department", Integer.class);
        return n == null ? 0 : n;
    }

    public void deleteAll() {
        jdbc.update("DELETE FROM department");
    }
}
