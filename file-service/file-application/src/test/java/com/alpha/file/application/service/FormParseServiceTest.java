package com.alpha.file.application.service;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.file.application.port.FormParseHandler;
import com.alpha.file.domain.model.FileId;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.model.FileUsage;
import com.alpha.file.domain.model.FormParseTask;
import com.alpha.file.domain.port.FileObjectRepository;
import com.alpha.file.domain.port.ObjectStoragePort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("FileService 表单解析任务持久化与父子血缘单元测试（零外部依赖）")
class FormParseServiceTest {

  @Mock
  IdGenerator idGenerator;
  @Mock
  ObjectStoragePort storagePort;
  @Mock
  FormParseHandler formParseHandler;
  @Mock
  FileObjectRepository fileRepository;
  @Mock
  DomainEventPublisher eventPublisher;

  @Test
  void shouldPersistParseTaskAndLineageOnPartialFailure() throws Exception {
    FormParseService service = new FormParseService(
        idGenerator, storagePort, formParseHandler, fileRepository, eventPublisher);

    FileObject source = FileObject.createUploaded(
        new FileId("SRC-1"), "ANNUITY/SRC-1.xlsx", "enroll.xlsx", "application/xlsx",
        128L, "sha", FileUsage.FORM, "ANNUITY_ENROLL", Map.of("batchId", "B-1"), "u-op-1");

    when(storagePort.get("ANNUITY/SRC-1.xlsx"))
        .thenReturn(new ByteArrayInputStream("dummy".getBytes(StandardCharsets.UTF_8)));
    when(idGenerator.nextId(FileId.class))
        .thenReturn(new FileId("SPLIT-1"), new FileId("ERR-1"));

    when(formParseHandler.parseToSplits(eq(source), any(), any())).thenAnswer(inv -> {
      Path workDir = inv.getArgument(2);
      Path ndjson = workDir.resolve("PLAN-ST-1.ndjson");
      Path errXlsx = workDir.resolve("errors.xlsx");
      Files.writeString(ndjson, "{\"xm\":\"张三\"}\n");
      Files.writeString(errXlsx, "err-bytes");
      return new FormParseHandler.ParseOutput(
          10, 2,
          List.of(new FormParseHandler.SplitPart("PLAN-ST-1", ndjson, 8, 2)),
          errXlsx);
    });

    service.parseAndPublishAsync(source);

    ArgumentCaptor<FileObject> savedFiles = ArgumentCaptor.forClass(FileObject.class);
    verify(fileRepository, times(2)).save(savedFiles.capture());
    assertThat(savedFiles.getAllValues())
        .allSatisfy(f -> assertThat(f.parentFileId()).isEqualTo("SRC-1"));

    ArgumentCaptor<FormParseTask> tasks = ArgumentCaptor.forClass(FormParseTask.class);
    verify(fileRepository, times(2)).saveParseTask(tasks.capture());
    FormParseTask finalTask = tasks.getAllValues().get(1);
    assertThat(finalTask.parseStatus()).isEqualTo("PARTIAL_FAILED");
    assertThat(finalTask.totalRows()).isEqualTo(10);
    assertThat(finalTask.errorCount()).isEqualTo(2);
    assertThat(finalTask.errorReportFileId()).isEqualTo("ERR-1");
    assertThat(finalTask.splits()).hasSize(1);
    verify(eventPublisher).publishFrom(source);

    when(fileRepository.findParseTask("SRC-1")).thenReturn(Optional.of(finalTask));
    assertThat(service.getParseResult("SRC-1").errorReportFileId()).isEqualTo("ERR-1");
  }
}
