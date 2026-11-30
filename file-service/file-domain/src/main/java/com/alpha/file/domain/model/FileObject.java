package com.alpha.file.domain.model;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.file.domain.event.FileParsedEvent;
import com.alpha.file.domain.event.FileUploadedEvent;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class FileObject extends AggregateRoot<FileId> {

  private final String storageKey;
  private final String originalFilename;
  private final String contentType;
  private final long size;
  private final String sha256;
  private final FileUsage usage;
  private final String bizType;
  private final Map<String, String> bizContext;
  private final String uploadedBy;
  private final Instant createdAt;

  private FileObject(
      FileId id,
      String storageKey,
      String originalFilename,
      String contentType,
      long size,
      String sha256,
      FileUsage usage,
      String bizType,
      Map<String, String> bizContext,
      String uploadedBy,
      Instant createdAt) {
    super(id);
    this.storageKey = Objects.requireNonNull(storageKey);
    this.originalFilename = Objects.requireNonNull(originalFilename);
    this.contentType = contentType;
    this.size = size;
    this.sha256 = sha256;
    this.usage = Objects.requireNonNull(usage);
    this.bizType = bizType;
    this.bizContext = bizContext == null ? Map.of() : Map.copyOf(bizContext);
    this.uploadedBy = uploadedBy;
    this.createdAt = createdAt;
  }

  public static FileObject createUploaded(
      FileId id,
      String storageKey,
      String originalFilename,
      String contentType,
      long size,
      String sha256,
      FileUsage usage,
      String bizType,
      Map<String, String> bizContext,
      String uploadedBy) {
    Instant now = Instant.now();
    FileObject file = new FileObject(
        id, storageKey, originalFilename, contentType, size, sha256,
        usage, bizType, bizContext, uploadedBy, now);
    file.registerEvent(new FileUploadedEvent(
        id.value(), now, bizType, file.bizContext, usage.name(), originalFilename, size));
    return file;
  }

  public static FileObject createDerived(
      FileId id,
      String storageKey,
      String filename,
      String contentType,
      long size,
      String sha256,
      String bizType,
      Map<String, String> bizContext,
      String createdBy) {
    return new FileObject(
        id, storageKey, filename, contentType, size, sha256,
        FileUsage.DERIVED, bizType, bizContext, createdBy, Instant.now());
  }

  public static FileObject reconstitute(
      FileId id,
      String storageKey,
      String originalFilename,
      String contentType,
      long size,
      String sha256,
      FileUsage usage,
      String bizType,
      Map<String, String> bizContext,
      String uploadedBy,
      Instant createdAt) {
    return new FileObject(
        id, storageKey, originalFilename, contentType, size, sha256,
        usage, bizType, bizContext, uploadedBy, createdAt);
  }

  public void markFormParsed(
      String parsedDataFileId,
      List<SplitFileInfo> splits,
      String errorReportFileId,
      int totalRows,
      int errorCount) {
    registerEvent(new FileParsedEvent(
        id().value(), Instant.now(), bizType, bizContext,
        parsedDataFileId, splits == null ? List.of() : List.copyOf(splits),
        errorReportFileId, errorCount > 0, totalRows, errorCount));
  }

  public String storageKey() {
    return storageKey;
  }

  public String originalFilename() {
    return originalFilename;
  }

  public String contentType() {
    return contentType;
  }

  public long size() {
    return size;
  }

  public String sha256() {
    return sha256;
  }

  public FileUsage usage() {
    return usage;
  }

  public String bizType() {
    return bizType;
  }

  public Map<String, String> bizContext() {
    return bizContext;
  }

  public String uploadedBy() {
    return uploadedBy;
  }

  public Instant createdAt() {
    return createdAt;
  }
}
