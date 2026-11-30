-- =============================================================================
-- MySQL 8.4 全平台初始化脚本（数据库: app）
-- 包含：Outbox 事件表、配置与码表、文件元数据、用户与权限中心、企业年金 Kernel
-- =============================================================================
USE app;

-- 1. 配置与字典码表（core/config）
CREATE TABLE IF NOT EXISTS sys_config_item (
  config_key   VARCHAR(128) NOT NULL PRIMARY KEY,
  config_value VARCHAR(512) NOT NULL,
  description  VARCHAR(256) NULL,
  updated_at   TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
);

CREATE TABLE IF NOT EXISTS sys_dict_item (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  dict_type  VARCHAR(64)  NOT NULL,
  item_code  VARCHAR(64)  NOT NULL,
  item_label VARCHAR(128) NOT NULL,
  sort_order INT          NOT NULL DEFAULT 0,
  enabled    BOOLEAN      NOT NULL DEFAULT TRUE,
  UNIQUE KEY uk_dict_type_code (dict_type, item_code)
);

INSERT IGNORE INTO sys_config_item (config_key, config_value, description) VALUES
  ('feature.annuity.multi-plan-split.enabled', 'true', '是否开启表单按计划自动拆单'),
  ('feature.annuity.approval.enabled', 'true', '是否开启提交前多级审批'),
  ('annuity.form.max-size-mb', '20', '表单上传最大限制(MB)');

INSERT IGNORE INTO sys_dict_item (dict_type, item_code, item_label, sort_order, enabled) VALUES
  ('OPERATION_MODE', 'SINGLE_TRUSTEE', '单受托模式', 1, TRUE),
  ('OPERATION_MODE', 'TRUSTEE_AND_ACCOUNT_MANAGER', '受托+账管(3+1)模式', 2, TRUE),
  ('BIZ_TYPE', 'ANNUITY_ENROLL', '员工加入企业计划', 1, TRUE),
  ('BIZ_TYPE', 'ANNUITY_PAY', '员工账户支付', 2, TRUE),
  ('BIZ_TYPE', 'ANNUITY_TRANSFER', '企业计划间转移', 3, TRUE);
