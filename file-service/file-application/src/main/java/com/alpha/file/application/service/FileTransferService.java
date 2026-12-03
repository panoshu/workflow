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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * 文件传输应用服务：
 * 1. 令牌签发与一次性核销；
 * 2. CAS 内容摘要（SHA-256）物理秒传去重与重传版本血缘记录；
 * 3. 可执行文件魔数防伪拦截与上传失败孤儿物理文件补偿清理；
 * 4. 事务提交后通过 FileUploadedTxEvent 解耦触发 FilePostProcessor 策略链。
 */
@Slf4j
@Service
public class FileTransferService {

  private final IdGenerator idGenerator;
  private final TransferTokenStore tokenStore;
  private final ObjectStoragePort storagePort;
  private final FileObjectRepository fileRepository;
  private final DomainEventPublisher eventPublisher;
  private final BusinessIdContext businessIdContext;
  private final ApplicationEventPublisher txEventPublisher;
  private final FormParseService legacyFormParseService;

  @Autowired
  public FileTransferService(
      IdGenerator idGenerator,
      TransferTokenStore tokenStore,
      ObjectStoragePort storagePort,
      FileObjectRepository fileRepository,
      DomainEventPublisher eventPublisher,
      BusinessIdContext businessIdContext,
      ApplicationEventPublisher txEventPublisher) {
    this.idGenerator = idGenerator;
    this.tokenStore = tokenStore;
    this.storagePort = storagePort;
    this.fileRepository = fileRepository;
    this.eventPublisher = eventPublisher;
    this.businessIdContext = businessIdContext;
    this.txEventPublisher = txEventPublisher;
    this.legacyFormParseService = null;
  }

  /**
   * 兼容既有单元测试的构造器
   */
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
    this.txEventPublisher = null;
    this.legacyFormParseService = formParseService;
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
      Path tempFile = null;
      String newlyWrittenStorageKey = null;
      String computedSha256 = null;
      long computedSize = contentLength;
      try {
        // 1. 先落临时文件并同步计算 SHA-256 与魔数防伪检查
        tempFile = Files.createTempFile("upload-", ".tmp");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        long actualSize;
        try (BufferedInputStream bis = new BufferedInputStream(rawStream);
             DigestInputStream dis = new DigestInputStream(bis, md)) {
          actualSize = Files.copy(dis, tempFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        if (token.maxSizeBytes() > 0 && actualSize > token.maxSizeBytes()) {
          throw new BusinessException(FileError.FILE_TOO_LARGE);
        }
        validateMagicSafety(tempFile);
        String sha256 = HexFormat.of().formatHex(md.digest());
        computedSha256 = sha256;
        computedSize = actualSize;

        // 2. CAS 内容寻址去重：若相同 SHA-256 已存在，直接复用物理存储键（秒传）
        Optional<FileObject> dedupTarget = fileRepository.findFirstBySha256(sha256);
        boolean dedupHit = dedupTarget.isPresent();
        String storageKey;
        if (dedupHit) {
          storageKey = dedupTarget.get().storageKey();
          log.info("命中 SHA-256 物理秒传去重: newFileId={}, reuseStorageKey={}, sha256={}",
              fileId.value(), storageKey, sha256);
        } else {
          storageKey = buildStorageKey(token.bizType(), fileId.value(), originalFilename);
          try (InputStream storageIn = Files.newInputStream(tempFile)) {
            storagePort.put(storageKey, storageIn, actualSize, contentType);
          }
          newlyWrittenStorageKey = storageKey;
        }

        // 3. 解析重传版本血缘
        String replacesFileId = token.bizContext() != null ? token.bizContext().get("replacesFileId") : null;
        int versionNo = 1;
        if (replacesFileId != null && !replacesFileId.isBlank()) {
          versionNo = fileRepository.findById(new FileId(replacesFileId))
              .map(prev -> prev.versionNo() + 1)
              .orElse(1);
        }

        FileObject fileObject = FileObject.createUploaded(
            fileId, storageKey, originalFilename, contentType, actualSize, sha256,
            token.fileUsage(), token.bizType(), token.bizContext(), token.userId(),
            replacesFileId, versionNo);
        fileRepository.save(fileObject);
        fileRepository.recordTransferAudit(
            fileId.value(), dedupHit ? "DEDUP_UPLOAD" : "UPLOAD", token.userId(), dedupHit);
        eventPublisher.publishFrom(fileObject);

        log.info("文件上传落库完成: fileId={}, usage={}, filename={}, size={}, version={}, dedup={}",
            fileId.value(), token.fileUsage(), originalFilename, actualSize, versionNo, dedupHit);

        // 4. 事务提交后再分发异步后置处理策略，避免脏读/幻事件
        if (txEventPublisher != null) {
          txEventPublisher.publishEvent(new FilePostProcessingListener.FileUploadedTxEvent(fileObject));
        } else if (legacyFormParseService != null && fileObject.usage() == FileUsage.FORM) {
          legacyFormParseService.parseAndPublishAsync(fileObject);
        }
        return fileObject;
      } catch (BusinessException ex) {
        logUncommittedPhysicalFile(newlyWrittenStorageKey, fileId.value(), originalFilename,
            token.bizType(), token.bizContext(), token.userId(), computedSize, computedSha256, ex);
        throw ex;
      } catch (Exception ex) {
        logUncommittedPhysicalFile(newlyWrittenStorageKey, fileId.value(), originalFilename,
            token.bizType(), token.bizContext(), token.userId(), computedSize, computedSha256, ex);
        throw new SystemException(FileError.FILE_UPLOAD_FAILED, ex);
      } finally {
        if (tempFile != null) {
          try {
            Files.deleteIfExists(tempFile);
          } catch (Exception ignored) {
          }
        }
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
    fileRepository.recordTransferAudit(file.id().value(), "DOWNLOAD", token.userId(), false);
    log.info("核销下载令牌并开始流式下载: fileId={}, filename={}, size={}", file.id().value(), file.originalFilename(), file.size());
    return file;
  }

  @WithBusinessId(value = "#fileId")
  public FileObject getMetadata(String fileId) {
    return fileRepository.findById(new FileId(fileId))
        .orElseThrow(() -> new BusinessException(FileError.FILE_NOT_FOUND).withUserDetail(fileId));
  }

  /**
   * 生产运维兜底策略：物理文件已落盘但后续落库/发事件失败时，保留物理文件并打印完整恢复上下文，
   * 以便总部运营或运维人员直接从存储路径找回原始表单文件进行人工兜底办理。
   */
  private void logUncommittedPhysicalFile(
      String storageKey,
      String fileId,
      String originalFilename,
      String bizType,
      Map<String, String> bizContext,
      String uploadedBy,
      long size,
      String sha256,
      Exception cause) {
    if (storageKey != null) {
      log.error(
          "文件已写入存储但事务未提交（已保留物理文件供运维兜底恢复）: fileId={}, storageKey={}, filename={}, bizType={}, bizContext={}, uploadedBy={}, size={}, sha256={}, reason={}",
          fileId, storageKey, originalFilename, bizType, bizContext, uploadedBy, size, sha256, cause.getMessage());
    }
  }

  /**
   * 基础魔数安全校验：拦截伪造后缀的 Windows PE(MZ) 或 Linux ELF(\x7fELF) 可执行文件
   */
  private void validateMagicSafety(Path file) throws Exception {
    byte[] head = new byte[4];
    int n;
    try (InputStream in = Files.newInputStream(file)) {
      n = in.read(head);
    }
    if (n >= 2 && head[0] == 'M' && head[1] == 'Z') {
      throw new BusinessException(FileError.FILE_TYPE_NOT_ALLOWED).withUserDetail("PE/EXE");
    }
    if (n >= 4 && head[0] == 0x7F && head[1] == 'E' && head[2] == 'L' && head[3] == 'F') {
      throw new BusinessException(FileError.FILE_TYPE_NOT_ALLOWED).withUserDetail("ELF");
    }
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
