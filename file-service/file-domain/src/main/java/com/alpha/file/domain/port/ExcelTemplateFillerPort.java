package com.alpha.file.domain.port;

import java.io.OutputStream;
import java.util.List;
import java.util.Map;

public interface ExcelTemplateFillerPort {

  void fill(
      String templateCode,
      Map<String, Object> headerData,
      List<Map<String, Object>> detailRows,
      OutputStream outputStream);
}
