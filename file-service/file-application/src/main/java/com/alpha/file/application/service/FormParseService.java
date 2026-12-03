package com.alpha.file.application.service;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.SystemException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.WithBusinessId;
import com.alpha.file.application.port.FormParseHandler;
import com.alpha.file.domain.exception.FileError;
import com.alpha.file.domain.model.FileId;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.model.FormParseTask;
import com.alpha.file.domain.model.SplitFileInfo;
import com.alpha.file.domain.port.FileObjectRepository;
import com.alpha.file.domain.port.ObjectStoragePort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 表单流式解析应用服务：持久化解析任务状态、拆单子文件明细与父子血缘，并支持结果主动查询。
 */
@Service
public class FormParseService {

  private static final Logger log = LoggerFactory.getLogger(FormParseService.class);

  private final IdGenerator idGenerator;
  private final ObjectStoragePort storagePort;
  private final FormParseHandler formParseHandler;
  private final FileObjectRepository fileRepository;
  private final DomainEventPublisher eventPublisher;

  public FormParseService(
      IdGenerator idGenerator,
      ObjectStoragePort storagePort,
      FormParseHandler formParseHandler,
      FileObjectRepository fileRepository,
      DomainEventPublisher eventPublisher) {
    this.idGenerator = idGenerator;
    this.storagePort = storagePort;
    this.formParseHandler = formParseHandler;
    this.fileRepository = fileRepository;
    this.eventPublisher = eventPublisher;
  }

  public FormParseTask getParseResult(String fileId) {
    return fileRepository.findParseTask(fileId)
        .orElseThrow(() -> new BusinessException(FileError.FILE_NOT_FOUND).withUserDetail("parseTask:" + fileId));
  }

  @Async
  @WithBusinessId(value = "#sourceFile.id()")
  @Transactional(rollbackFor = Exception.class)
  public void parseAndPublishAsync(FileObject sourceFile) {
    String sourceId = sourceFile.id().value();
    Instant startedAt = Instant.now();
    fileRepository.saveParseTask(new FormParseTask(
        sourceId, sourceFile.bizType(), "PARSING", 0, 0, 0, null, null, startedAt, null, List.of()));
    log.info("开始异步流式解析表单: sourceFileId={}, bizType={}, filename={}",
        sourceId, sourceFile.bizType(), sourceFile.originalFilename());
    Path workDir = null;
    try {
      workDir = Files.createTempDirectory("form-parse-");
      FormParseHandler.ParseOutput output;
      try (InputStream excelStream = storagePort.get(sourceFile.storageKey())) {
        output = formParseHandler.parseToSplits(sourceFile, excelStream, workDir);
      }

      List<SplitFileInfo> splitInfos = new ArrayList<>();
      for (FormParseHandler.SplitPart part : output.splits()) {
        FileId splitFileId = idGenerator.nextId(FileId.class);
        String ndjsonKey = "derived/" + splitFileId.value() + "_" + part.splitKey() + ".ndjson";
        long size = Files.size(part.ndjsonPath());
        try (InputStream in = Files.newInputStream(part.ndjsonPath())) {
          storagePort.put(ndjsonKey, in, size, "application/x-ndjson");
        }
        FileObject derived = FileObject.createDerived(
            splitFileId, ndjsonKey, sourceFile.originalFilename() + "." + part.splitKey() + ".ndjson",
            "application/x-ndjson", size, null,
            sourceFile.bizType(), sourceFile.bizContext(), sourceFile.uploadedBy(), sourceId);
        fileRepository.save(derived);
        splitInfos.add(new SplitFileInfo(part.splitKey(), splitFileId.value(), part.rowCount(), part.errorCount()));
      }

      String errorReportFileId = null;
      if (output.errorReportExcelPath() != null && Files.exists(output.errorReportExcelPath())) {
        FileId errId = idGenerator.nextId(FileId.class);
        String errKey = "derived/" + errId.value() + "_errors.xlsx";
        long errSize = Files.size(output.errorReportExcelPath());
        try (InputStream errIn = Files.newInputStream(output.errorReportExcelPath())) {
          storagePort.put(errKey, errIn, errSize,
              "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        }
        FileObject errFile = FileObject.createDerived(
            errId, errKey, "校验错误_" + sourceFile.originalFilename(),
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            errSize, null, sourceFile.bizType(), sourceFile.bizContext(), sourceFile.uploadedBy(), sourceId);
        fileRepository.save(errFile);
        errorReportFileId = errId.value();
      }

      String parseStatus = output.errorCount() > 0 ? "PARTIAL_FAILED" : "SUCCESS";
      fileRepository.saveParseTask(new FormParseTask(
          sourceId, sourceFile.bizType(), parseStatus,
          output.totalRows(), output.errorCount(), splitInfos.size(),
          errorReportFileId, null, startedAt, Instant.now(), splitInfos));

      String defaultParsedId = splitInfos.isEmpty() ? null : splitInfos.get(0).parsedDataFileId();
      sourceFile.markFormParsed(defaultParsedId, splitInfos, errorReportFileId, output.totalRows(), output.errorCount());
      eventPublisher.publishFrom(sourceFile);

      log.info("表单解析完成并落库结果: sourceFileId={}, status={}, totalRows={}, errorCount={}, splitCount={}, errorReportFileId={}",
          sourceId, parseStatus, output.totalRows(), output.errorCount(), splitInfos.size(), errorReportFileId);
    } catch (Exception ex) {
      log.error("表单解析失败: sourceFileId={}", sourceId, ex);
      fileRepository.saveParseTask(new FormParseTask(
          sourceId, sourceFile.bizType(), "FAILED",
          0, 0, 0, null, ex.getMessage(), startedAt, Instant.now(), List.of()));
      throw new SystemException(FileError.FORM_PARSE_FAILED, ex).withContext("fileId", sourceId);
    } finally {
      if (workDir != null) {
        try (var walk = Files.walk(workDir)) {
          walk.sorted(Comparator.reverseOrder()).forEach(path -> {
            try {
              Files.deleteIfExists(path);
            } catch (Exception ignored) {
            }
          });
        } catch (Exception ignored) {
        }
      }
    }
  }
}
