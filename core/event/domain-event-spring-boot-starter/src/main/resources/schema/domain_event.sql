-- 1. 本地事务发件箱表（Transactional Outbox）
CREATE TABLE IF NOT EXISTS domain_event_outbox
(
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '单调递增序列号，决定同 business_id 下的严格发布顺序',
    event_id      VARCHAR(64)  NOT NULL COMMENT '全局唯一事件ID（用于消费端幂等去重）',
    business_id   VARCHAR(64)  NOT NULL COMMENT '业务ID（同 business_id 严格串行顺序投递，无业务ID时填默认值 DEFAULT）',
    event_type    VARCHAR(255) NOT NULL COMMENT '事件全限定类名或稳定事件类型标识',
    payload       MEDIUMTEXT   NOT NULL COMMENT '事件 JSON 序列化内容（支持超过 64KB 的复杂领域事件）',
    occurred_at   DATETIME(6)  NOT NULL COMMENT '事件发生时间(UTC)',
    trace_parent  VARCHAR(128) NULL COMMENT 'W3C traceparent 上下文，用于异步补发还原链路',
    status        VARCHAR(16)  NOT NULL COMMENT '状态: PENDING / SENT / DEAD',
    retry_count   INT          NOT NULL DEFAULT 0 COMMENT '已重试次数',
    next_retry_at DATETIME(6)  NOT NULL COMMENT '下次允许投递时间(UTC)',
    last_error    VARCHAR(512) NULL COMMENT '最近一次投递失败原因',
    locked_by     VARCHAR(64)  NULL COMMENT '当前持有租约的实例节点标识',
    locked_until  TIMESTAMP(6) NULL COMMENT '租约过期时间',
    created_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间(UTC)',
    updated_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '更新时间(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_event_id (event_id),
    KEY idx_status_next_retry_id (status, next_retry_at, id),
    KEY idx_business_id_status_id (business_id, status, id),
    KEY idx_status_retry_biz_id (status, next_retry_at, business_id, id),
    KEY idx_status_updated_at (status, updated_at)
) ENGINE = InnoDB
    DEFAULT CHARSET = utf8mb4
    COLLATE = utf8mb4_0900_ai_ci
    COMMENT = '领域事件本地发件箱';

-- 2. 消费端幂等去重表（防止重复投递导致重复消费）
CREATE TABLE IF NOT EXISTS domain_event_consumed
(
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    event_id      VARCHAR(64)  NOT NULL COMMENT '事件唯一ID',
    consumer_name VARCHAR(128) NOT NULL COMMENT '消费者处理器标识',
    business_id   VARCHAR(64)  NOT NULL COMMENT '关联业务ID',
    consumed_at   DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '消费完成时间(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_event_consumer (event_id, consumer_name),
    KEY idx_business_id (business_id)
) ENGINE = InnoDB
    DEFAULT CHARSET = utf8mb4
    COLLATE = utf8mb4_0900_ai_ci
    COMMENT = '领域事件消费幂等记录表';
