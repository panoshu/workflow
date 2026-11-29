package com.alpha.core.domain.event;

import java.time.Instant;

/**
 * 领域事件契约。
 */
public interface DomainEvent {

  String aggregateId();

  /**
   * 事件发生时间。
   */
  Instant occurredAt();
}
