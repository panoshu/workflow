package com.alpha.file.domain.model;

import java.time.Instant;
import java.util.List;

/**
 * 表单解析任务及拆单过程记录领域模型。
 */
public record FormParseTask(
    String fileId,
    String bizType,
    String parseStatus,
    int totalRows,
    int errorCount,
    int splitCount,
    String errorReportFileId,
    String errorMessage,
    Instant startedAt,
    Instant finishedAt,
    List<SplitFileInfo> splits
) {
}
