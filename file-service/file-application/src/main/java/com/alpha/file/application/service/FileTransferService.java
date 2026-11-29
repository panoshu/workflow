package com.alpha.file.application.service;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.SystemException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.WithBusinessId;
import com.alpha.file.domain.exception.FileError;
import com.alpha.file.domain.model.FileId;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.model.FileUsage;
import com.alpha.file.domain.model.TransferToken;
import com.alpha.file.domain.port.FileObjectRepository;
import com.alpha.file.domain.port.ObjectStoragePort;
import com.alpha.file.domain.port.TransferTokenStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@Slf4j
@Service
public class FileTransferService {

  private final IdGenerator idGenerator;
  private final TransferTokenStore tokenStore;
  private final ObjectStoragePort storagePort;
  private final FileObjectRepository fileRepository;
  private final DomainEventPublisher eventPublisher;
  private final BusinessIdContext businessIdContext;
  private final FormParseService formParseService;

  public FileTransferService(
      IdGenerator idGenerator,
      TransferTokenStore tokenStore,
      ObjectStoragePort storagePort,
      FileObjectRepository fileRepository,
      DomainEventPublisher eventPublisher,
      BusinessIdContext businessIdContext,
      FormParseService formParseService) {
    this.idGenerator = idGenerator;
    this.tokenStore = tokenStore;
    this.storagePort = storagePort;
    this.fileRepository = fileRepository;
    this.eventPublisher = eventPublisher;
    this.businessIdContext = businessIdContext;
    this.formParseService = formParseService;
  }

  public TransferToken issueUploadToken(
      String bizType,
      Map<String, String> bizContext,
      String userId,
      FileUsage usage,
      long maxSizeBytes,
      List<String> allowedExtensions,
      int maxCount,
      long ttlSeconds) {
    TransferToken token = new TransferToken(
        UUID.randomUUID().toString().replace("-", ""),
        TransferToken.TokenType.UPLOAD,
        bizType,
        bizContext,
        userId,
        usage,
        maxSizeBytes,
        allowedExtensions == null ? List.of() : allowedExtensions,
        Math.max(1, maxCount),
        null,
        Instant.now().plusSeconds(ttlSeconds));
    tokenStore.save(token);
    log.info("签发传输令牌: type={}, bizType={}, userId={}, expiresAt={}", token.type(), token.bizType(), userId, token.expiresAt());
    return token;
  }

  @WithBusinessId(value = "#fileId")
  public TransferToken issueDownloadToken(String fileId, String userId, long ttlSeconds) {
    FileObject file = getMetadata(fileId);
    TransferToken token = new TransferToken(
        UUID.randomUUID().toString().replace("-", ""),
        TransferToken.TokenType.DOWNLOAD,
        file.bizType(),
        file.bizContext(),
        userId,
        file.usage(),
        file.size(),
        List.of(),
        1,
        file.id().value(),
        Instant.now().plusSeconds(ttlSeconds));
    tokenStore.save(token);
    log.info("签发传输令牌: type={}, bizType={}, userId={}, expiresAt={}", token.type(), token.bizType(), userId, token.expiresAt());
    return token;
  }

  @Transactional(rollbackFor = Exception.class)
  public FileObject handleUpload(
      String tokenStr,
      String originalFilename,
      String contentType,
      long contentLength,
      InputStream rawStream) {
    TransferToken token = tokenStore.consumeUploadToken(tokenStr);
    if (token.maxSizeBytes() > 0 && contentLength > token.maxSizeBytes()) {
      throw new BusinessException(FileError.FILE_TOO_LARGE);
    }
    validateExtension(originalFilename, token.allowedExtensions());

    FileId fileId = idGenerator.nextId(FileId.class);
    return businessIdContext.callWith(fileId, () -> {
      String storageKey = buildStorageKey(token.bizType(), fileId.value(), originalFilename);
      try (BufferedInputStream bis = new BufferedInputStream(rawStream);
           DigestInputStream dis = new DigestInputStream(bis, MessageDigest.getInstance("SHA-256"))) {
        storagePort.put(storageKey, dis, contentLength, contentType);
        String sha256 = HexFormat.of().formatHex(dis.getMessageDigest().digest());

        FileObject fileObject = FileObject.createUploaded(
            fileId, storageKey, originalFilename, contentType, contentLength, sha256,
            token.fileUsage(), token.bizType(), token.bizContext(), token.userId());
        fileRepository.save(fileObject);
        eventPublisher.publishFrom(fileObject);
        log.info("文件上传落库并发布领域事件: fileId={}, usage={}, filename={}, size={}", fileId.value(), token.fileUsage(), originalFilename, contentLength);

        if (fileObject.usage() == FileUsage.FORM) {
          formParseService.parseAndPublishAsync(fileObject);
        }
        return fileObject;
      } catch (BusinessException ex) {
        throw ex;
      } catch (Exception ex) {
        throw new SystemException(FileError.FILE_UPLOAD_FAILED, ex);
      }
    });
  }

  @WithBusinessId(value = "#fileId")
  public InputStream openDownloadStream(String fileId) {
    FileObject file = getMetadata(fileId);
    return storagePort.get(file.storageKey());
  }

  public FileObject consumeDownloadToken(String tokenStr) {
    TransferToken token = tokenStore.consumeDownloadToken(tokenStr);
    FileObject file = getMetadata(token.targetFileId());
    log.info("核销下载令牌并开始流式下载: fileId={}, filename={}, size={}", file.id().value(), file.originalFilename(), file.size());
    return file;
  }

  @WithBusinessId(value = "#fileId")
  public FileObject getMetadata(String fileId) {
    return fileRepository.findById(new FileId(fileId))
        .orElseThrow(() -> new BusinessException(FileError.FILE_NOT_FOUND).withUserDetail(fileId));
  }

  private void validateExtension(String filename, List<String> allowedExtensions) {
    if (allowedExtensions == null || allowedExtensions.isEmpty()) {
      return;
    }
    String ext = "";
    int dot = filename == null ? -1 : filename.lastIndexOf('.');
    if (dot >= 0 && dot < filename.length() - 1) {
      ext = filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
    boolean matched = allowedExtensions.stream()
        .map(s -> s.toLowerCase(Locale.ROOT))
        .anyMatch(ext::equals);
    if (!matched) {
      throw new BusinessException(FileError.FILE_TYPE_NOT_ALLOWED).withUserDetail(ext);
    }
  }

  private String buildStorageKey(String bizType, String fileId, String filename) {
    LocalDate today = LocalDate.now();
    String safeBiz = (bizType == null || bizType.isBlank()) ? "default" : bizType;
    return String.format("%s/%d/%02d/%s_%s", safeBiz, today.getYear(), today.getMonthValue(), fileId, filename);
  }
}
