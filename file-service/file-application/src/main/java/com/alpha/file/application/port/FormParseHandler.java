package com.alpha.file.application.port;

import com.alpha.file.domain.model.FileObject;

import java.io.InputStream;
import java.nio.file.Path;

public interface FormParseHandler {

  ParseSummary parseToNdjson(FileObject sourceFile, InputStream excelStream, Path ndjsonOut);

  record ParseSummary(int totalRows, int errorCount) {}
}
