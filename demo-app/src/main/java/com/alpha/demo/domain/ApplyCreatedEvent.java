package com.alpha.demo.domain;

import com.alpha.core.domain.event.DomainEvent;

import java.time.Instant;

/**
 * 事件 1：申请单在批次下创建完成
 */
public record ApplyCreatedEvent(
    String aggregateId,
    String parentBatchId,
    String portfolioCode,
    Instant occurredAt) implements DomainEvent {
}
