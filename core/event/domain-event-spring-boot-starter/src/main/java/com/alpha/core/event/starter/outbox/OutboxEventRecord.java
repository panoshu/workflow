package com.alpha.core.event.starter.outbox;

import java.time.Instant;

public record OutboxEventRecord(
    Long id,
    String eventId,
    String businessId,
    String eventType,
    String payload,
    Instant occurredAt,
    String traceParent,
    String status,
    int retryCount,
    Instant nextRetryAt,
    String lastError,
    String lockedBy,
    Instant lockedUntil) {

  public static final String STATUS_PENDING = "PENDING";
  public static final String STATUS_SENT = "SENT";
  public static final String STATUS_DEAD = "DEAD";
  public static final String DEFAULT_BUSINESS_ID = "DEFAULT";
}
