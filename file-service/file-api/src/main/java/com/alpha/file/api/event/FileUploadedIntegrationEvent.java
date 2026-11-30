package com.alpha.file.api.event;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.domain.event.DomainEventType;

import java.time.Instant;
import java.util.Map;

@DomainEventType("file.uploaded.v1")
public record FileUploadedIntegrationEvent(
    String aggregateId,
    Instant occurredAt,
    String bizType,
    Map<String, String> bizContext,
    String fileUsage,
    String originalFilename,
    long size
) implements DomainEvent {
}
