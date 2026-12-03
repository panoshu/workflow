-- =====================================================================
-- Auth Service MySQL 8.4 / H2(MySQL Mode) 初始化脚本
-- 包含：用户、客户渠道与协议状态、计划元数据、角色权限、菜单、规则、代办、登录与变更审计流水
-- =====================================================================

CREATE TABLE IF NOT EXISTS auth_sys_user (
  user_id               VARCHAR(64)  NOT NULL PRIMARY KEY,
  username              VARCHAR(64)  NOT NULL,
  password_hash         VARCHAR(128) NOT NULL,
  channel               VARCHAR(32)  NOT NULL,
  customer_code         VARCHAR(64)  NULL,
  mobile                VARCHAR(32)  NULL,
  enabled               BOOLEAN      NOT NULL DEFAULT TRUE,
  last_face_verified_at TIMESTAMP(3) NULL,
  UNIQUE KEY uk_user_channel (username, channel),
  KEY idx_mobile_channel (mobile, channel)
);

CREATE TABLE IF NOT EXISTS auth_customer_channel_config (
  customer_code              VARCHAR(64)  NOT NULL PRIMARY KEY,
  internet_enabled           BOOLEAN      NOT NULL DEFAULT FALSE,
  branch_enabled             BOOLEAN      NOT NULL DEFAULT FALSE,
  allowed_login_modes_json   TEXT         NULL,
  accepted_agreement_version VARCHAR(32)  NULL,
  agreement_accepted_by      VARCHAR(64)  NULL,
  agreement_accepted_at      TIMESTAMP(3) NULL
);

CREATE TABLE IF NOT EXISTS auth_plan_metadata (
  plan_code            VARCHAR(64)  NOT NULL PRIMARY KEY,
  plan_name            VARCHAR(128) NOT NULL,
  customer_code        VARCHAR(64)  NOT NULL,
  product_code         VARCHAR(64)  NULL,
  operation_mode       VARCHAR(64)  NOT NULL,
  account_manager_code VARCHAR(64)  NOT NULL
);

CREATE TABLE IF NOT EXISTS auth_user_plan_role (
  id        BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id   VARCHAR(64) NOT NULL,
  plan_code VARCHAR(64) NOT NULL,
  role_code VARCHAR(64) NOT NULL,
  UNIQUE KEY uk_user_plan_role (user_id, plan_code, role_code)
);

CREATE TABLE IF NOT EXISTS auth_role_permission (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  role_code       VARCHAR(64)  NOT NULL,
  permission_code VARCHAR(128) NOT NULL,
  UNIQUE KEY uk_role_perm (role_code, permission_code)
);

CREATE TABLE IF NOT EXISTS auth_sys_menu (
  menu_code       VARCHAR(64)  NOT NULL PRIMARY KEY,
  menu_name       VARCHAR(128) NOT NULL,
  path            VARCHAR(128) NOT NULL,
  channel         VARCHAR(32)  NOT NULL,
  operation_mode  VARCHAR(64)  NOT NULL,
  permission_code VARCHAR(128) NULL,
  plan_required   BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE TABLE IF NOT EXISTS auth_plan_biz_rule (
  rule_id              VARCHAR(64) NOT NULL PRIMARY KEY,
  match_dimension      VARCHAR(32) NOT NULL,
  match_value          VARCHAR(64) NOT NULL,
  allow_biz_types_json TEXT        NULL,
  deny_biz_types_json  TEXT        NULL
);

CREATE TABLE IF NOT EXISTS auth_biz_delegation (
  delegation_id    VARCHAR(64)  NOT NULL PRIMARY KEY,
  source_plan_code VARCHAR(64)  NOT NULL,
  target_type      VARCHAR(32)  NOT NULL,
  target_id        VARCHAR(64)  NOT NULL,
  biz_types_json   TEXT         NOT NULL,
  valid_from       TIMESTAMP(3) NOT NULL,
  valid_to         TIMESTAMP(3) NOT NULL
);

-- 登录轨迹与步骤审计日志表
CREATE TABLE IF NOT EXISTS auth_login_log (
  id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
  login_trace_id     VARCHAR(64)  NOT NULL,
  channel            VARCHAR(32)  NOT NULL,
  login_mode         VARCHAR(32)  NOT NULL,
  user_id            VARCHAR(64)  NULL,
  username_or_mobile VARCHAR(64)  NULL,
  customer_code      VARCHAR(64)  NULL,
  step_trace         TEXT         NULL,
  result_status      VARCHAR(32)  NOT NULL,
  failure_reason     VARCHAR(256) NULL,
  occurred_at        TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY idx_login_user_time (user_id, occurred_at)
);

-- 用户/角色/权限/配置不可篡改变更历史流水表
CREATE TABLE IF NOT EXISTS auth_change_audit_log (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  audit_id    VARCHAR(64)  NOT NULL,
  target_type VARCHAR(32)  NOT NULL,
  target_id   VARCHAR(128) NOT NULL,
  action      VARCHAR(32)  NOT NULL,
  operator_id VARCHAR(64)  NOT NULL,
  before_json TEXT         NULL,
  after_json  TEXT         NULL,
  remark      VARCHAR(256) NULL,
  occurred_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY idx_audit_target (target_type, target_id)
);

-- Seed data (idempotent)
INSERT IGNORE INTO auth_customer_channel_config
  (customer_code, internet_enabled, branch_enabled, allowed_login_modes_json, accepted_agreement_version, agreement_accepted_by, agreement_accepted_at)
VALUES
  ('000234', TRUE, TRUE, '["SMS_PWD","UKEY_PWD","ENTERPRISE_UKEY_MOBILE","QR_CODE"]', 'v1.0', 'u-op-1', CURRENT_TIMESTAMP(3));

INSERT IGNORE INTO auth_plan_metadata VALUES
  ('PLAN-ST-1', '单受托测试计划', '000234', 'PROD-1', 'SINGLE_TRUSTEE', 'ABC'),
  ('PLAN-31-2', '3+1测试计划',   '000234', 'PROD-1', 'TRUSTEE_AND_ACCOUNT_MANAGER', 'CCB');

INSERT IGNORE INTO auth_sys_user
  (user_id, username, password_hash, channel, customer_code, mobile, enabled, last_face_verified_at)
VALUES
  ('u-op-1', 'op1', '123456', 'INTERNET', '000234',   '13800138000', TRUE, CURRENT_TIMESTAMP(3)),
  ('u-hq-1', 'hq1', '123456', 'HQ',       'INTERNAL', '13800138001', TRUE, CURRENT_TIMESTAMP(3)),
  ('u-br-1', 'br1', '123456', 'BRANCH',   'INTERNAL', '13800138002', TRUE, CURRENT_TIMESTAMP(3));

INSERT IGNORE INTO auth_user_plan_role (user_id, plan_code, role_code) VALUES
  ('u-op-1', 'PLAN-ST-1', 'ROLE_OP'),
  ('u-op-1', 'PLAN-31-2', 'ROLE_OP'),
  ('u-hq-1', 'GLOBAL',    'ROLE_HQ_ADMIN'),
  ('u-br-1', 'GLOBAL',    'ROLE_BRANCH_TELLER');

INSERT IGNORE INTO auth_role_permission (role_code, permission_code) VALUES
  ('ROLE_OP',            'ANNUITY_PAY:VIEW'),
  ('ROLE_OP',            'ANNUITY_PAY:APPLY'),
  ('ROLE_OP',            'ANNUITY_ENROLL:VIEW'),
  ('ROLE_OP',            'ANNUITY_ENROLL:APPLY'),
  ('ROLE_AUDITOR',       'ANNUITY_PAY:VIEW'),
  ('ROLE_AUDITOR',       'ANNUITY_PAY:APPROVE'),
  ('ROLE_AUDITOR',       'ANNUITY_ENROLL:VIEW'),
  ('ROLE_AUDITOR',       'ANNUITY_ENROLL:APPROVE'),
  ('ROLE_HQ_ADMIN',      'SYS:CUSTOMER:OPEN'),
  ('ROLE_HQ_ADMIN',      'SYS:CONFIG:WRITE'),
  ('ROLE_HQ_ADMIN',      'SYS:NOTICE:PUBLISH'),
  ('ROLE_HQ_ADMIN',      'SYS:NOTIFY:SEND'),
  ('ROLE_HQ_ADMIN',      'SYS:AUDIT:VIEW'),
  ('ROLE_HQ_ADMIN',      'ANNUITY_PAY:VIEW'),
  ('ROLE_HQ_ADMIN',      'ANNUITY_PAY:APPLY'),
  ('ROLE_HQ_ADMIN',      'ANNUITY_PAY:APPROVE'),
  ('ROLE_HQ_ADMIN',      'ANNUITY_ENROLL:VIEW'),
  ('ROLE_HQ_ADMIN',      'ANNUITY_ENROLL:APPLY'),
  ('ROLE_HQ_ADMIN',      'ANNUITY_ENROLL:APPROVE'),
  ('ROLE_BRANCH_TELLER', 'BRANCH:RECORD:QUERY');

INSERT IGNORE INTO auth_sys_menu VALUES
  ('PAY_ST',    '员工支付录入（单受托）', '/pay/st',         'INTERNET', 'SINGLE_TRUSTEE',              'ANNUITY_PAY:APPLY',   TRUE),
  ('PAY_31',    '员工支付录入（3+1）',   '/pay/31',         'INTERNET', 'TRUSTEE_AND_ACCOUNT_MANAGER', 'ANNUITY_PAY:APPLY',   TRUE),
  ('HQ_OPEN',   '客户服务开通',         '/hq/open',        'HQ',       'ALL',                         'SYS:CUSTOMER:OPEN',   FALSE),
  ('HQ_PAY_ST', '代办支付录入（单受托）', '/hq/pay/st',      'HQ',       'SINGLE_TRUSTEE',              'ANNUITY_PAY:APPLY',   TRUE),
  ('HQ_PAY_31', '代办支付录入（3+1）',   '/hq/pay/31',      'HQ',       'TRUSTEE_AND_ACCOUNT_MANAGER', 'ANNUITY_PAY:APPLY',   TRUE),
  ('BR_QUERY',  '网点办理记录查询',     '/branch/records', 'BRANCH',   'ALL',                         'BRANCH:RECORD:QUERY', FALSE),
  ('BR_PAY_ST', '员工支付录入（单受托）', '/pay/st',         'BRANCH',   'SINGLE_TRUSTEE',              'ANNUITY_PAY:APPLY',   TRUE);

INSERT IGNORE INTO auth_plan_biz_rule VALUES
  ('R1', 'OPERATION_MODE',  'SINGLE_TRUSTEE', '[]',             '["ANNUITY_TRANSFER"]'),
  ('R2', 'ACCOUNT_MANAGER', 'ABC',            '["ABC_REPORT"]', '[]');
