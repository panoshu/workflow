package com.alpha.file.infrastructure.generator;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.SystemException;
import com.alpha.file.domain.exception.FileError;
import com.alpha.file.domain.port.ExcelTemplateFillerPort;
import org.apache.fesod.sheet.ExcelWriter;
import org.apache.fesod.sheet.FesodSheet;
import org.apache.fesod.sheet.write.metadata.WriteSheet;
import org.apache.fesod.sheet.write.metadata.fill.FillConfig;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;

@Component
public class FesodExcelTemplateFillerAdapter implements ExcelTemplateFillerPort {

  @Override
  public void fill(
      String templateCode,
      Map<String, Object> headerData,
      List<Map<String, Object>> detailRows,
      OutputStream outputStream) {
    ClassPathResource resource = new ClassPathResource("form-templates/" + templateCode + ".xlsx");
    if (!resource.exists()) {
      throw new BusinessException(FileError.TEMPLATE_NOT_FOUND).withUserDetail(templateCode);
    }
    try (InputStream templateIn = resource.getInputStream();
         ExcelWriter excelWriter = FesodSheet.write(outputStream).withTemplate(templateIn).build()) {
      WriteSheet writeSheet = FesodSheet.writerSheet().build();
      if (headerData != null && !headerData.isEmpty()) {
        excelWriter.fill(headerData, writeSheet);
      }
      if (detailRows != null && !detailRows.isEmpty()) {
        FillConfig fillConfig = FillConfig.builder().forceNewRow(Boolean.TRUE).build();
        excelWriter.fill(detailRows, fillConfig, writeSheet);
      }
    } catch (IOException ex) {
      throw new SystemException(FileError.FORM_GENERATE_FAILED, ex).withContext("templateCode", templateCode);
    }
  }
}
