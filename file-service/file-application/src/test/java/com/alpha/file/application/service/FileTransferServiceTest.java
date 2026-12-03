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
import static org.mockito.ArgumentMatchers.*;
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

  @Test
  void shouldDeduplicateBySha256AndRejectPeMagic() {
    FileTransferService service = new FileTransferService(
        idGenerator, tokenStore, storagePort, fileRepository,
        eventPublisher, businessIdContext, formParseService);

    // 1. 伪造 .xlsx 后缀的可执行文件头 (MZ) 必须拦截
    TransferToken tok1 = new TransferToken(
        "t1", TransferToken.TokenType.UPLOAD, "ANNUITY", Map.of(),
        "u-1", FileUsage.FORM, 1024L, List.of("xlsx"), 1, null, Instant.now().plusSeconds(60));
    when(tokenStore.consumeUploadToken("t1")).thenReturn(tok1);
    when(idGenerator.nextId(FileId.class)).thenReturn(new FileId("f-bad"));
    when(businessIdContext.callWith(eq(new FileId("f-bad")), ArgumentMatchers.<Supplier<FileObject>>any()))
        .thenAnswer(inv -> inv.<Supplier<FileObject>>getArgument(1).get());
    byte[] peBytes = new byte[]{'M', 'Z', 0x01, 0x02};
    assertThatThrownBy(() -> service.handleUpload(
        "t1", "fake.xlsx", "application/xlsx", peBytes.length, new ByteArrayInputStream(peBytes)))
        .isInstanceOf(BusinessException.class);

    // 2. CAS SHA-256 命中秒传去重 + 重传版本号递增 + 不重复写物理存储
    TransferToken tok2 = new TransferToken(
        "t2", TransferToken.TokenType.UPLOAD, "ANNUITY", Map.of("replacesFileId", "f-old"),
        "u-1", FileUsage.FORM, 1024L, List.of("xlsx"), 1, null, Instant.now().plusSeconds(60));
    when(tokenStore.consumeUploadToken("t2")).thenReturn(tok2);
    when(idGenerator.nextId(FileId.class)).thenReturn(new FileId("f-new"));
    when(businessIdContext.callWith(eq(new FileId("f-new")), ArgumentMatchers.<Supplier<FileObject>>any()))
        .thenAnswer(inv -> inv.<Supplier<FileObject>>getArgument(1).get());

    FileObject existing = FileObject.createUploaded(
        new FileId("f-old"), "ANNUITY/2026/12/f-old.xlsx", "old.xlsx", "application/xlsx",
        3L, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        FileUsage.FORM, "ANNUITY", Map.of(), "u-1");
    when(fileRepository.findFirstBySha256("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"))
        .thenReturn(java.util.Optional.of(existing));
    when(fileRepository.findById(new FileId("f-old"))).thenReturn(java.util.Optional.of(existing));

    byte[] abc = "abc".getBytes(StandardCharsets.UTF_8);
    FileObject deduped = service.handleUpload("t2", "reupload.xlsx", "application/xlsx", abc.length, new ByteArrayInputStream(abc));
    assertThat(deduped.storageKey()).isEqualTo("ANNUITY/2026/12/f-old.xlsx");
    assertThat(deduped.versionNo()).isEqualTo(2);
    assertThat(deduped.replacesFileId()).isEqualTo("f-old");
    verify(storagePort, org.mockito.Mockito.never()).put(eq("ANNUITY/2026/12/f-new_reupload.xlsx"), any(), anyLong(), any());
  }
}
