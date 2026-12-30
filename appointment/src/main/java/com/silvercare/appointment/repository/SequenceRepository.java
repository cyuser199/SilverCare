package com.silvercare.appointment.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 业务流水号（预约单号 APT-YYYYMMDD-NNNN 使用，行级锁保证并发下不重复）。 */
@Repository
public class SequenceRepository {

    private final JdbcTemplate jdbc;

    public SequenceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void save(String name, long initialValue) {
        jdbc.update("DELETE FROM biz_sequence WHERE seq_name = ?", name);
        jdbc.update("INSERT INTO biz_sequence (seq_name, next_val) VALUES (?, ?)", name, initialValue);
    }

    /** 原子递增并返回最新值（在事务内持有该行锁直到提交）。 */
    public long next(String name) {
        int updated = jdbc.update("UPDATE biz_sequence SET next_val = next_val + 1 WHERE seq_name = ?", name);
        if (updated == 0) {
            jdbc.update("INSERT INTO biz_sequence (seq_name, next_val) VALUES (?, 1)", name);
            return 1L;
        }
        Long value = jdbc.queryForObject("SELECT next_val FROM biz_sequence WHERE seq_name = ?", Long.class, name);
        return value == null ? 1L : value;
    }
}
