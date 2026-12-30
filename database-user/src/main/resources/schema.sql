-- 新建的独立 H2 模拟库，启动一次初始化一次。不要对存量业务库执行。
CREATE TABLE app_user (
  id VARCHAR(32) PRIMARY KEY,
  password_hash CHAR(60) NOT NULL,
  name VARCHAR(20) NOT NULL CHECK (CHAR_LENGTH(TRIM(name)) BETWEEN 2 AND 20),
  phone CHAR(11) NOT NULL UNIQUE CHECK (REGEXP_LIKE(phone, '^1[3-9][0-9]{9}$')),
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE family_member (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id VARCHAR(32) NOT NULL REFERENCES app_user(id),
  name VARCHAR(20) NOT NULL CHECK (CHAR_LENGTH(TRIM(name)) BETWEEN 2 AND 20),
  relation VARCHAR(4) NOT NULL CHECK (relation IN ('女儿','儿子')),
  phone CHAR(11),
  notify_allowed BOOLEAN NOT NULL DEFAULT FALSE,
  deleted BOOLEAN NOT NULL DEFAULT FALSE,
  version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE (user_id, id), UNIQUE (user_id, phone),
  CHECK ((deleted AND phone IS NULL AND NOT notify_allowed) OR
    (NOT deleted AND phone IS NOT NULL AND REGEXP_LIKE(phone, '^1[3-9][0-9]{9}$')))
);
-- 协同组联调样本：appointment_no 为跨服务逻辑键，不写预约模块的表。
CREATE TABLE care_schedule (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id VARCHAR(32) NOT NULL REFERENCES app_user(id),
  appointment_no VARCHAR(32) NOT NULL UNIQUE,
  hospital_id VARCHAR(16) NOT NULL,
  department_id VARCHAR(16) NOT NULL,
  visit_date DATE NOT NULL,
  visit_time TIME NOT NULL,
  departure TIME NOT NULL,
  accompany BOOLEAN NOT NULL DEFAULT FALSE,
  remind BOOLEAN NOT NULL DEFAULT FALSE,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(user_id,id), CHECK (departure < visit_time)
);
CREATE INDEX ix_schedule_user_day ON care_schedule(user_id,visit_date,visit_time);
CREATE TABLE care_material (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  schedule_id BIGINT NOT NULL REFERENCES care_schedule(id),
  item_name VARCHAR(64) NOT NULL,
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(schedule_id,item_name)
);
CREATE TABLE notification_receipt (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id VARCHAR(32) NOT NULL,
  family_id BIGINT NOT NULL,
  schedule_id BIGINT NOT NULL,
  confirm_id CHAR(36) NOT NULL UNIQUE,
  status VARCHAR(12) NOT NULL CHECK(status IN ('SIMULATED','FAILED')),
  created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY(user_id,family_id) REFERENCES family_member(user_id,id),
  FOREIGN KEY(user_id,schedule_id) REFERENCES care_schedule(user_id,id),
  UNIQUE(schedule_id,family_id)
);
