package com.alpha.file.domain.event;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.domain.event.DomainEventType;

import java.time.Instant;
import java.util.Map;

@DomainEventType("file.form.parsed.v1")
public record FileParsedEvent(
    String aggregateId,
    Instant occurredAt,
    String bizType,
    Map<String, String> bizContext,
    String parsedDataFileId,
    String errorReportFileId,
    int totalRows,
    int errorCount
) implements DomainEvent {}
