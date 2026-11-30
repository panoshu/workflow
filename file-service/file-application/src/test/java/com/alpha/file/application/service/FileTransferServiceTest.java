package com.alpha.file.application.service;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.file.domain.model.FileId;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.model.FileUsage;
import com.alpha.file.domain.model.TransferToken;
import com.alpha.file.domain.port.FileObjectRepository;
import com.alpha.file.domain.port.ObjectStoragePort;
import com.alpha.file.domain.port.TransferTokenStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileTransferServiceTest {

  @Mock
  IdGenerator idGenerator;
  @Mock
  TransferTokenStore tokenStore;
  @Mock
  ObjectStoragePort storagePort;
  @Mock
  FileObjectRepository fileRepository;
  @Mock
  DomainEventPublisher eventPublisher;
  @Mock
  BusinessIdContext businessIdContext;
  @Mock
  FormParseService formParseService;

  @Test
  void shouldRejectOversizedOrDisallowedExtension() {
    FileTransferService service = new FileTransferService(
        idGenerator, tokenStore, storagePort, fileRepository,
        eventPublisher, businessIdContext, formParseService);

    TransferToken token = new TransferToken(
        "tok", TransferToken.TokenType.UPLOAD, "ANNUITY", Map.of(),
        "u-1", FileUsage.FORM, 10L, List.of("xlsx"), 1, null, Instant.now().plusSeconds(60));
    when(tokenStore.consumeUploadToken("tok")).thenReturn(token);

    assertThatThrownBy(() -> service.handleUpload(
        "tok", "big.xlsx", "application/xlsx", 100L, new ByteArrayInputStream(new byte[0])))
        .isInstanceOf(BusinessException.class);

    assertThatThrownBy(() -> service.handleUpload(
        "tok", "bad.exe", "application/octet-stream", 5L, new ByteArrayInputStream(new byte[5])))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void shouldStoreFileAndPublishEventOnValidUpload() {
    FileTransferService service = new FileTransferService(
        idGenerator, tokenStore, storagePort, fileRepository,
        eventPublisher, businessIdContext, formParseService);

    TransferToken token = new TransferToken(
        "tok", TransferToken.TokenType.UPLOAD, "ANNUITY", Map.of(),
        "u-1", FileUsage.FORM, 1024L, List.of("xlsx"), 1, null, Instant.now().plusSeconds(60));
    when(tokenStore.consumeUploadToken("tok")).thenReturn(token);
    when(idGenerator.nextId(FileId.class)).thenReturn(new FileId("f-123"));
    when(businessIdContext.callWith(
        eq(new FileId("f-123")), ArgumentMatchers.<Supplier<FileObject>>any()))
        .thenAnswer(inv -> inv.<Supplier<FileObject>>getArgument(1).get());

    byte[] data = "abc".getBytes(StandardCharsets.UTF_8);
    FileObject saved = service.handleUpload("tok", "ok.xlsx", "application/xlsx", data.length, new ByteArrayInputStream(data));

    assertThat(saved.id().value()).isEqualTo("f-123");
    assertThat(saved.sha256()).isNotBlank();
    verify(fileRepository).save(saved);
    verify(eventPublisher).publishFrom(saved);
    verify(formParseService).parseAndPublishAsync(saved);
  }
}
