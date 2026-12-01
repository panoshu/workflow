-- =====================================================================
-- File Service 表结构（兼容 MySQL 8.4 与 H2 MySQL 模式）
-- 包含：文件元数据（支持 CAS 去重与版本血缘）、表单解析任务、拆单明细、传输审计流水
-- =====================================================================

CREATE TABLE IF NOT EXISTS file_object (
  file_id           VARCHAR(64)  NOT NULL PRIMARY KEY,
  storage_key       VARCHAR(512) NOT NULL,
  original_filename VARCHAR(255) NOT NULL,
  content_type      VARCHAR(128) NULL,
  file_size         BIGINT       NOT NULL,
  sha256            VARCHAR(64)  NULL,
  file_usage        VARCHAR(32)  NOT NULL,
  biz_type          VARCHAR(64)  NULL,
  biz_context_json  TEXT         NULL,
  uploaded_by       VARCHAR(64)  NULL,
  parent_file_id    VARCHAR(64)  NULL,
  replaces_file_id  VARCHAR(64)  NULL,
  version_no        INT          NOT NULL DEFAULT 1,
  created_at        TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_file_object_biz (biz_type, created_at),
  INDEX idx_file_object_sha256 (sha256),
  INDEX idx_file_object_parent (parent_file_id)
);

-- 表单解析任务与汇总结果表
CREATE TABLE IF NOT EXISTS file_parse_task (
  file_id              VARCHAR(64)  NOT NULL PRIMARY KEY,
  biz_type             VARCHAR(64)  NULL,
  parse_status         VARCHAR(32)  NOT NULL,
  total_rows           INT          NOT NULL DEFAULT 0,
  error_count          INT          NOT NULL DEFAULT 0,
  split_count          INT          NOT NULL DEFAULT 0,
  error_report_file_id VARCHAR(64)  NULL,
  error_message        VARCHAR(512) NULL,
  started_at           TIMESTAMP(3) NULL,
  finished_at          TIMESTAMP(3) NULL
);

-- 表单拆单子文件明细表
CREATE TABLE IF NOT EXISTS file_parse_split (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  source_file_id VARCHAR(64)  NOT NULL,
  split_key      VARCHAR(128) NOT NULL,
  split_file_id  VARCHAR(64)  NOT NULL,
  row_count      INT          NOT NULL DEFAULT 0,
  error_count    INT          NOT NULL DEFAULT 0,
  created_at     TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_split_source (source_file_id)
);

-- 文件上传/下载传输审计流水表
CREATE TABLE IF NOT EXISTS file_transfer_audit (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  file_id     VARCHAR(64) NOT NULL,
  action      VARCHAR(32) NOT NULL,
  operator_id VARCHAR(64) NULL,
  dedup_hit   BOOLEAN     NOT NULL DEFAULT FALSE,
  occurred_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_transfer_file (file_id, occurred_at)
);

-- 数据库动态表单解析与校验配置表
CREATE TABLE IF NOT EXISTS file_form_parse_profile (
  profile_key  VARCHAR(128) NOT NULL PRIMARY KEY,
  biz_type     VARCHAR(64)  NOT NULL,
  description  VARCHAR(256) NULL,
  profile_json TEXT         NOT NULL,
  enabled      BOOLEAN      NOT NULL DEFAULT TRUE,
  updated_at   TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  INDEX idx_profile_biz (biz_type, enabled)
);
