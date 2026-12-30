-- 银发暖诊 · 预约模块表结构（H2 / MySQL 兼容；表名与字段为小写下划线）
-- 日期用 DATE、时刻用 TIME，不把展示文案存成日期；主键 id，时间字段 created_at / updated_at。

DROP TABLE IF EXISTS appointment_event;
DROP TABLE IF EXISTS appointment;
DROP TABLE IF EXISTS slot;
DROP TABLE IF EXISTS department;
DROP TABLE IF EXISTS hospital;
DROP TABLE IF EXISTS biz_sequence;

CREATE TABLE hospital (
    id         VARCHAR(16)  PRIMARY KEY,
    name       VARCHAR(64)  NOT NULL,
    alias      VARCHAR(128),
    level      VARCHAR(16)  NOT NULL,
    address    VARCHAR(128) NOT NULL,
    phone      VARCHAR(32)  NOT NULL,
    intro      VARCHAR(255),
    created_at TIMESTAMP    NOT NULL,
    updated_at TIMESTAMP    NOT NULL
);

CREATE TABLE department (
    id          VARCHAR(16)  PRIMARY KEY,
    hospital_id VARCHAR(16)  NOT NULL,
    name        VARCHAR(64)  NOT NULL,
    alias       VARCHAR(128),
    location    VARCHAR(128) NOT NULL,
    description VARCHAR(255),
    created_at  TIMESTAMP    NOT NULL,
    updated_at  TIMESTAMP    NOT NULL
);
CREATE INDEX idx_department_hospital ON department (hospital_id);

CREATE TABLE slot (
    id            VARCHAR(40) PRIMARY KEY,
    hospital_id   VARCHAR(16) NOT NULL,
    department_id VARCHAR(16) NOT NULL,
    slot_date     DATE        NOT NULL,
    period        VARCHAR(10) NOT NULL,
    start_time    TIME        NOT NULL,
    end_time      TIME        NOT NULL,
    doctor        VARCHAR(64) NOT NULL,
    capacity      INT         NOT NULL,
    booked        INT         NOT NULL DEFAULT 0,
    status        VARCHAR(10) NOT NULL DEFAULT 'OPEN',
    created_at    TIMESTAMP   NOT NULL,
    updated_at    TIMESTAMP   NOT NULL,
    CONSTRAINT ck_slot_booked CHECK (booked >= 0 AND booked <= capacity)
);
CREATE INDEX idx_slot_query ON slot (hospital_id, department_id, slot_date);

CREATE TABLE appointment (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    appointment_no   VARCHAR(32)  NOT NULL,
    user_id          VARCHAR(32)  NOT NULL,
    patient_name     VARCHAR(50)  NOT NULL,
    phone            VARCHAR(20)  NOT NULL,
    hospital_id      VARCHAR(16)  NOT NULL,
    department_id    VARCHAR(16)  NOT NULL,
    slot_id          VARCHAR(40)  NOT NULL,
    appointment_date DATE         NOT NULL,
    period           VARCHAR(10)  NOT NULL,
    start_time       TIME         NOT NULL,
    end_time         TIME         NOT NULL,
    doctor           VARCHAR(64)  NOT NULL,
    location         VARCHAR(128) NOT NULL,
    status           VARCHAR(16)  NOT NULL,
    confirm_id       VARCHAR(64),
    reschedule_count INT          NOT NULL DEFAULT 0,
    remark           VARCHAR(200),
    cancel_reason    VARCHAR(200),
    cancelled_at     TIMESTAMP,
    created_at       TIMESTAMP    NOT NULL,
    updated_at       TIMESTAMP    NOT NULL,
    CONSTRAINT uk_appointment_no UNIQUE (appointment_no),
    CONSTRAINT uk_appointment_confirm UNIQUE (confirm_id)
);
CREATE INDEX idx_appointment_user ON appointment (user_id, status);
CREATE INDEX idx_appointment_slot ON appointment (slot_id, status);

CREATE TABLE appointment_event (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    appointment_id BIGINT       NOT NULL,
    action         VARCHAR(16)  NOT NULL,
    from_slot_id   VARCHAR(40),
    to_slot_id     VARCHAR(40),
    detail         VARCHAR(255) NOT NULL,
    created_at     TIMESTAMP    NOT NULL
);
CREATE INDEX idx_event_appointment ON appointment_event (appointment_id);

-- 业务流水号（预约单号 APT-YYYYMMDD-NNNN）
CREATE TABLE biz_sequence (
    seq_name VARCHAR(32) PRIMARY KEY,
    next_val BIGINT      NOT NULL
);
