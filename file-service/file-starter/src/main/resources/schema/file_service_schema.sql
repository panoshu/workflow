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
  created_at        TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  INDEX idx_file_object_biz (biz_type, created_at)
);
