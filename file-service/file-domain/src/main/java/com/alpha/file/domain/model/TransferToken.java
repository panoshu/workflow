package com.alpha.file.domain.model;

import com.alpha.file.api.dto.FileUsage;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record TransferToken(
    String token,
    TokenType type,
    String bizType,
    Map<String, String> bizContext,
    String userId,
    FileUsage fileUsage,
    long maxSizeBytes,
    List<String> allowedExtensions,
    int maxCount,
    String targetFileId,
    Instant expiresAt
) {
  public enum TokenType { UPLOAD, DOWNLOAD }
}
