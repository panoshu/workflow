CREATE TABLE IF NOT EXISTS annuity_business_batch (
  batch_id             VARCHAR(64)  NOT NULL PRIMARY KEY,
  biz_type             VARCHAR(64)  NOT NULL,
  customer_code        VARCHAR(64)  NOT NULL,
  product_code         VARCHAR(64)  NULL,
  plan_code            VARCHAR(64)  NULL,
  operation_mode       VARCHAR(64)  NOT NULL,
  account_manager_code VARCHAR(64)  NULL,
  operator_id          VARCHAR(64)  NOT NULL,
  apply_ids_json       TEXT         NULL,
  created_at           TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);

CREATE TABLE IF NOT EXISTS annuity_apply_order (
  apply_id             VARCHAR(64)  NOT NULL PRIMARY KEY,
  batch_id             VARCHAR(64)  NOT NULL,
  biz_type             VARCHAR(64)  NOT NULL,
  customer_code        VARCHAR(64)  NOT NULL,
  product_code         VARCHAR(64)  NULL,
  plan_code            VARCHAR(64)  NOT NULL,
  operation_mode       VARCHAR(64)  NOT NULL,
  account_manager_code VARCHAR(64)  NULL,
  operator_id          VARCHAR(64)  NOT NULL,
  parsed_data_file_id  VARCHAR(64)  NULL,
  error_report_file_id VARCHAR(64)  NULL,
  status               VARCHAR(32)  NOT NULL,
  blockers_json        TEXT         NULL,
  warnings_json        TEXT         NULL,
  warnings_confirmed   BOOLEAN      NOT NULL DEFAULT FALSE,
  materials_json       TEXT         NULL,
  acceptance_no        VARCHAR(64)  NULL,
  receipt_file_id      VARCHAR(64)  NULL,
  reject_reason        VARCHAR(512) NULL,
  created_at           TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_apply_batch (batch_id),
  INDEX idx_apply_conflict (biz_type, plan_code, status)
);

CREATE TABLE IF NOT EXISTS annuity_approval_instance (
  approval_id        VARCHAR(64)  NOT NULL PRIMARY KEY,
  apply_id           VARCHAR(64)  NOT NULL UNIQUE,
  submitter_id       VARCHAR(64)  NOT NULL,
  nodes_json         TEXT         NOT NULL,
  current_node_index INT          NOT NULL,
  status             VARCHAR(32)  NOT NULL,
  actions_json       TEXT         NOT NULL,
  created_at         TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);
