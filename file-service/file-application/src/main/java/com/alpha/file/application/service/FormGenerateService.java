package com.alpha.file.application.service;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.SystemException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.file.domain.exception.FileError;
import com.alpha.file.domain.model.FileId;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.port.ExcelTemplateFillerPort;
import com.alpha.file.domain.port.FileObjectRepository;
import com.alpha.file.domain.port.ObjectStoragePort;
import com.alpha.file.domain.port.PdfGeneratorPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class FormGenerateService {

  private final IdGenerator idGenerator;
  private final BusinessIdContext businessIdContext;
  private final ExcelTemplateFillerPort excelFiller;
  private final PdfGeneratorPort pdfGenerator;
  private final ObjectStoragePort storagePort;
  private final FileObjectRepository fileRepository;

  public FormGenerateService(
      IdGenerator idGenerator,
      BusinessIdContext businessIdContext,
      ExcelTemplateFillerPort excelFiller,
      PdfGeneratorPort pdfGenerator,
      ObjectStoragePort storagePort,
      FileObjectRepository fileRepository) {
    this.idGenerator = idGenerator;
    this.businessIdContext = businessIdContext;
    this.excelFiller = excelFiller;
    this.pdfGenerator = pdfGenerator;
    this.storagePort = storagePort;
    this.fileRepository = fileRepository;
  }

  @Transactional(rollbackFor = Exception.class)
  public FileObject generateFromTemplate(
      String bizType,
      Map<String, String> bizContext,
      String templateCode,
      String targetFormat,
      String outputFilename,
      String createdBy,
      Map<String, Object> headerData,
      List<Map<String, Object>> detailRows) {

    FileId fileId = idGenerator.nextId(FileId.class);
    return businessIdContext.callWith(fileId, () -> {
      String format = targetFormat == null ? "EXCEL" : targetFormat.toUpperCase(Locale.ROOT);
      Path tempOut = null;
      try {
        String ext = "PDF".equals(format) ? ".pdf" : ".xlsx";
        String contentType = "PDF".equals(format)
            ? "application/pdf"
            : "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        tempOut = Files.createTempFile("gen-", ext);

        try (OutputStream out = Files.newOutputStream(tempOut)) {
          if ("EXCEL".equals(format)) {
            excelFiller.fill(templateCode, headerData, detailRows, out);
          } else if ("PDF".equals(format)) {
            Map<String, Object> model = new HashMap<>();
            if (headerData != null) model.putAll(headerData);
            model.put("detailRows", detailRows == null ? List.of() : detailRows);
            pdfGenerator.generate(templateCode, model, out);
          } else {
            throw new BusinessException(FileError.UNSUPPORTED_TARGET_FORMAT).withUserDetail(format);
          }
        }

        long size = Files.size(tempOut);
        String finalName = (outputFilename != null && !outputFilename.isBlank())
            ? outputFilename
            : (templateCode + ext);
        String storageKey = "generated/" + fileId.value() + "_" + finalName;

        try (InputStream in = Files.newInputStream(tempOut)) {
          storagePort.put(storageKey, in, size, contentType);
        }

        FileObject generated = FileObject.createDerived(
            fileId, storageKey, finalName, contentType, size, null,
            bizType, bizContext, createdBy);
        fileRepository.save(generated);
        return generated;
      } catch (BusinessException ex) {
        throw ex;
      } catch (Exception ex) {
        throw new SystemException(FileError.FORM_GENERATE_FAILED, ex).withContext("templateCode", templateCode);
      } finally {
        if (tempOut != null) {
          try {
            Files.deleteIfExists(tempOut);
          } catch (Exception ignored) {
          }
        }
      }
    });
  }
}
