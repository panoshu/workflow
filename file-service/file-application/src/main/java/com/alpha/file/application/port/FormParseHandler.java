package com.alpha.file.application.port;

import com.alpha.file.domain.model.FileObject;

import java.io.InputStream;
import java.nio.file.Path;

/**
 * 表单流式解析执行端口，由 infrastructure 层基于 Apache Fesod 实现。
 */
public interface FormParseHandler {

  ParseSummary parseToNdjson(FileObject sourceFile, InputStream excelStream, Path ndjsonOut);

  record ParseSummary(int totalRows, int errorCount) {}
}
