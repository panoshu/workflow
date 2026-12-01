package com.alpha.file.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class FileDtos {

  private FileDtos() {
  }

  public record IssueUploadTokenRequest(
      String bizType,
      Map<String, String> bizContext,
      String userId,
      FileUsageDto fileUsage,
      long maxSizeBytes,
      List<String> allowedExtensions,
      int maxCount
  ) {
  }

  public record UploadTokenResponse(String token, String uploadUrl, Instant expiresAt) {
  }

  public record IssueDownloadTokenRequest(String fileId, String userId) {
  }

  public record DownloadTokenResponse(String token, String downloadUrl, Instant expiresAt) {
  }

  public record FileMetadataResponse(
      String fileId,
      String originalFilename,
      String contentType,
      long size,
      String sha256,
      FileUsageDto usage,
      String bizType,
      Map<String, String> bizContext,
      Instant createdAt
  ) {
  }

  public record ParseSplitItem(
      String splitKey,
      String splitFileId,
      int rowCount,
      int errorCount
  ) {
  }

  public record FormParseResultResponse(
      String fileId,
      String bizType,
      String parseStatus,
      int totalRows,
      int errorCount,
      int splitCount,
      String errorReportFileId,
      String errorMessage,
      Instant startedAt,
      Instant finishedAt,
      List<ParseSplitItem> splits
  ) {
  }

  public record FileGenerateRequest(
      String bizType,
      Map<String, String> bizContext,
      String templateCode,
      String targetFormat, // EXCEL | PDF
      String outputFilename,
      String createdBy,
      Map<String, Object> headerData,
      List<Map<String, Object>> detailRows
  ) {
  }

  public record FileGenerateResponse(String fileId, String filename, long size) {
  }
}
