package com.alpha.file.application.port;

import com.alpha.file.domain.model.FileObject;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;

public interface FormParseHandler {

  ParseOutput parseToSplits(FileObject sourceFile, InputStream excelStream, Path workDir);

  record SplitPart(String splitKey, Path ndjsonPath, int rowCount, int errorCount) {
  }

  record ParseOutput(
      int totalRows,
      int errorCount,
      List<SplitPart> splits,
      Path errorReportExcelPath
  ) {
  }
}
