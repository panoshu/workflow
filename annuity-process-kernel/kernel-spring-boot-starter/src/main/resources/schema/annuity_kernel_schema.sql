CREATE TABLE IF NOT EXISTS annuity_business_batch (
    batch_id VARCHAR(64) PRIMARY KEY,
    biz_type VARCHAR(64) NOT NULL,
    customer_code VARCHAR(64) NOT NULL,
    product_code VARCHAR(64) NOT NULL,
    plan_code VARCHAR(64) NOT NULL,
    operation_mode VARCHAR(64) NOT NULL,
    account_manager_code VARCHAR(64),
    operator_id VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    apply_ids_json TEXT NOT NULL,
    completed_apply_ids_json TEXT NOT NULL,
    failed_apply_ids_json TEXT NOT NULL,
    cancel_reason VARCHAR(512),
    created_at TIMESTAMP NOT NULL
    );

CREATE TABLE IF NOT EXISTS annuity_apply_order (
    apply_id VARCHAR(64) PRIMARY KEY,
    batch_id VARCHAR(64) NOT NULL,
    biz_type VARCHAR(64) NOT NULL,
    customer_code VARCHAR(64) NOT NULL,
    product_code VARCHAR(64) NOT NULL,
    plan_code VARCHAR(64) NOT NULL,
    operation_mode VARCHAR(64) NOT NULL,
    account_manager_code VARCHAR(64),
    operator_id VARCHAR(64) NOT NULL,
    configured_steps_json TEXT NOT NULL,
    current_step_index INT NOT NULL,
    status VARCHAR(32) NOT NULL,
    pending_action_json TEXT,
    waiting_event_type VARCHAR(128),
    acceptance_no VARCHAR(64),
    attributes_json TEXT NOT NULL,
    trails_json TEXT NOT NULL,
    reject_reason VARCHAR(512),
    created_at TIMESTAMP NOT NULL
    );

CREATE TABLE IF NOT EXISTS annuity_approval_instance (
    approval_id VARCHAR(64) PRIMARY KEY,
    apply_id VARCHAR(64) NOT NULL,
    submitter_id VARCHAR(64) NOT NULL,
    nodes_json TEXT NOT NULL,
    current_node_index INT NOT NULL,
    status VARCHAR(32) NOT NULL,
    actions_json TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL
    );

-- 业务流程与审批配置表（按业务服务与 biz_type 隔离管理）
CREATE TABLE IF NOT EXISTS t_annuity_process_profile (
  profile_key   VARCHAR(128) NOT NULL PRIMARY KEY,
  biz_type      VARCHAR(64)  NOT NULL,
  owner_service VARCHAR(64)  NOT NULL DEFAULT 'demo-app',
  description   VARCHAR(256) NULL,
  profile_json  TEXT         NOT NULL,
  enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
  updated_at    TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  INDEX idx_kernel_profile_biz (biz_type, enabled)
);
