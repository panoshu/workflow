package com.alpha.file.domain.event;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.domain.event.DomainEventType;

import java.time.Instant;
import java.util.Map;

@DomainEventType("file.uploaded.v1")
public record FileUploadedEvent(
    String aggregateId,
    Instant occurredAt,
    String bizType,
    Map<String, String> bizContext,
    String fileUsage,
    String originalFilename,
    long size
) implements DomainEvent {
}
