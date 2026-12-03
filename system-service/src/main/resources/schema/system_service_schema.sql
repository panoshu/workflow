-- 站内信与业务公告表结构（兼容 MySQL 8.4 与 H2 MySQL 模式）
CREATE TABLE IF NOT EXISTS sys_site_message (
  message_id        VARCHAR(64)  NOT NULL PRIMARY KEY,
  recipient_user_id VARCHAR(64)  NOT NULL,
  channel           VARCHAR(32)  NOT NULL,
  category          VARCHAR(32)  NOT NULL,
  title             VARCHAR(128) NOT NULL,
  content           TEXT         NOT NULL,
  biz_ref_id        VARCHAR(64)  NULL,
  is_read           BOOLEAN      NOT NULL DEFAULT FALSE,
  created_at        TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  read_at           TIMESTAMP(3) NULL,
  KEY idx_msg_user_read (recipient_user_id, is_read, created_at)
);

CREATE TABLE IF NOT EXISTS sys_notice (
  notice_id             VARCHAR(64)  NOT NULL PRIMARY KEY,
  title                 VARCHAR(128) NOT NULL,
  content               TEXT         NOT NULL,
  target_channel        VARCHAR(32)  NOT NULL DEFAULT 'ALL',
  target_operation_mode VARCHAR(64)  NOT NULL DEFAULT 'ALL',
  target_plan_code      VARCHAR(64)  NOT NULL DEFAULT 'ALL',
  force_ack             BOOLEAN      NOT NULL DEFAULT FALSE,
  enabled               BOOLEAN      NOT NULL DEFAULT TRUE,
  created_by            VARCHAR(64)  NOT NULL,
  created_at            TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);

CREATE TABLE IF NOT EXISTS sys_notice_ack (
  id        BIGINT AUTO_INCREMENT PRIMARY KEY,
  notice_id VARCHAR(64)  NOT NULL,
  user_id   VARCHAR(64)  NOT NULL,
  acked_at  TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_notice_user (notice_id, user_id)
);

-- 预置演示站内信与强确认公告
INSERT IGNORE INTO sys_site_message
  (message_id, recipient_user_id, channel, category, title, content, biz_ref_id, is_read)
VALUES
  ('MSG-INIT-1', 'u-op-1', 'INTERNET', 'SYSTEM', '欢迎使用企业年金网上营业厅', '您绑定的 PLAN-ST-1 与 PLAN-31-2 已就绪，可在线发起员工加入与支付申请。', 'PLAN-ST-1', FALSE),
  ('MSG-INIT-2', 'u-hq-1', 'HQ',       'AUDIT',  '待关注：新客户开通指南', '总部运营人员可通过“新客户开通与经办人”页签一站式开通渠道、计划与账号。', 'SYS', FALSE);

INSERT IGNORE INTO sys_notice
  (notice_id, title, content, target_channel, target_operation_mode, target_plan_code, force_ack, enabled, created_by)
VALUES
  ('NOTICE-2026-01', '关于规范企业年金批量表单报送格式的业务公告',
   '请各企业经办人注意：上传员工加入或支付 Excel 表单时，请勿修改第 5 行机读字段编码；单受托计划暂不支持发起受托转移业务。请确认知晓后继续办理。',
   'INTERNET', 'ALL', 'ALL', TRUE, TRUE, 'u-hq-1');

-- 统一多渠道通知投递流水表（站内信/短信/邮件）
CREATE TABLE IF NOT EXISTS sys_notification_log (
  id                BIGINT AUTO_INCREMENT PRIMARY KEY,
  notification_id   VARCHAR(64)  NOT NULL,
  channel           VARCHAR(32)  NOT NULL,
  recipient_user_id VARCHAR(64)  NULL,
  recipient_address VARCHAR(128) NULL,
  title             VARCHAR(128) NOT NULL,
  status            VARCHAR(16)  NOT NULL,
  error_message     VARCHAR(512) NULL,
  biz_ref_id        VARCHAR(64)  NULL,
  sent_at           TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY idx_notify_ref (biz_ref_id, sent_at),
  KEY idx_notify_user (recipient_user_id, sent_at)
);
