package com.alpha.file.domain.model;

/**
 * 表单拆分产物索引：每个拆分键对应一份独立的 NDJSON 文件 ID，供下游业务按单消费。
 */
public record SplitFileInfo(
    String splitKey,
    String parsedDataFileId,
    int rowCount,
    int errorCount
) {
}
