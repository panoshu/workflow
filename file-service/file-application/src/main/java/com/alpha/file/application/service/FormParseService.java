package com.alpha.file.application.service;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.WithBusinessId;
import com.alpha.file.application.port.FormParseHandler;
import com.alpha.file.domain.model.FileId;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.port.FileObjectRepository;
import com.alpha.file.domain.port.ObjectStoragePort;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

@Service
public class FormParseService {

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

  /**
   * 异步流式解析表单（observability-spring-boot-starter 的 OtelContextTaskDecorator 会自动透传 TraceId 与 BusinessId）。
   */
  @Async
  @WithBusinessId(value = "#sourceFile.id()")
  @Transactional(rollbackFor = Exception.class)
  public void parseAndPublishAsync(FileObject sourceFile) {
    Path tempNdjson = null;
    try (InputStream excelStream = storagePort.get(sourceFile.storageKey())) {
      tempNdjson = Files.createTempFile("parsed-", ".ndjson");
      FormParseHandler.ParseSummary summary = formParseHandler.parseToNdjson(sourceFile, excelStream, tempNdjson);

      FileId parsedId = idGenerator.nextId(FileId.class);
      String ndjsonKey = "derived/" + parsedId.value() + ".ndjson";
      long size = Files.size(tempNdjson);
      try (InputStream ndjsonIn = Files.newInputStream(tempNdjson)) {
        storagePort.put(ndjsonKey, ndjsonIn, size, "application/x-ndjson");
      }

      FileObject derived = FileObject.createDerived(
          parsedId, ndjsonKey, sourceFile.originalFilename() + ".ndjson",
          "application/x-ndjson", size, null,
          sourceFile.bizType(), sourceFile.bizContext(), sourceFile.uploadedBy());
      fileRepository.save(derived);

      sourceFile.markFormParsed(parsedId.value(), null, summary.totalRows(), summary.errorCount());
      eventPublisher.publishFrom(sourceFile);
    } catch (Exception ex) {
      throw new RuntimeException("表单解析失败, fileId=" + sourceFile.id().value(), ex);
    } finally {
      if (tempNdjson != null) {
        try { Files.deleteIfExists(tempNdjson); } catch (Exception ignored) {}
      }
    }
  }
}
