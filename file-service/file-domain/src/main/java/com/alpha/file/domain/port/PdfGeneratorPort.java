package com.alpha.file.domain.port;

import java.io.OutputStream;
import java.util.Map;

public interface PdfGeneratorPort {

  void generate(String templateCode, Map<String, Object> dataModel, OutputStream outputStream);
}
