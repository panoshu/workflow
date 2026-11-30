package com.alpha.file.domain.event;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.domain.event.DomainEventType;
import com.alpha.file.domain.model.SplitFileInfo;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@DomainEventType("file.form.parsed.v1")
public record FileParsedEvent(
    String aggregateId,
    Instant occurredAt,
    String bizType,
    Map<String, String> bizContext,
    String parsedDataFileId,
    List<SplitFileInfo> splits,
    String errorReportFileId,
    boolean hasErrors,
    int totalRows,
    int errorCount
) implements DomainEvent {
}
