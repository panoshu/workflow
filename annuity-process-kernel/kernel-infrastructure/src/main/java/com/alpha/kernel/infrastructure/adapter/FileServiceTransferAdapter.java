package com.alpha.kernel.infrastructure.adapter;

import com.alpha.file.api.client.FileServiceClient;
import com.alpha.file.api.dto.FileDtos;
import com.alpha.file.api.dto.FileUsageDto;
import com.alpha.kernel.application.port.FileTransferPort;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 基于 file-service 的文件传输与流式读取适配器（Infrastructure 层）。
 */
@Component
public class FileServiceTransferAdapter implements FileTransferPort {

  private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
  };

  private final FileServiceClient fileServiceClient;
  private final RestClient fileServiceRestClient;
  private final ObjectMapper objectMapper;

  public FileServiceTransferAdapter(
      FileServiceClient fileServiceClient,
      @Qualifier("kernelFileRestClient") RestClient fileServiceRestClient,
      ObjectMapper objectMapper) {
    this.fileServiceClient = fileServiceClient;
    this.fileServiceRestClient = fileServiceRestClient;
    this.objectMapper = objectMapper;
  }

  @Override
  public TransferCredential issueFormUploadToken(
      String batchId, String bizType, String customerCode, String userId) {
    FileDtos.UploadTokenResponse resp =
        fileServiceClient
            .issueUploadToken(
                new FileDtos.IssueUploadTokenRequest(
                    bizType,
                    Map.of("batchId", batchId, "customerCode", customerCode),
                    userId,
                    FileUsageDto.FORM,
                    20 * 1024 * 1024L,
                    List.of("xlsx", "xls"),
                    1))
            .data();
    return new TransferCredential(resp.token(), resp.uploadUrl(), null, resp.expiresAt().getEpochSecond());
  }

  @Override
  public TransferCredential issueMaterialUploadToken(
      String applyId, String bizType, String userId, int maxCount) {
    FileDtos.UploadTokenResponse resp =
        fileServiceClient
            .issueUploadToken(
                new FileDtos.IssueUploadTokenRequest(
                    bizType,
                    Map.of("applyId", applyId),
                    userId,
                    FileUsageDto.GENERAL,
                    50 * 1024 * 1024L,
                    List.of("pdf", "jpg", "jpeg", "png", "zip"),
                    Math.max(1, maxCount)))
            .data();
    return new TransferCredential(resp.token(), resp.uploadUrl(), null, resp.expiresAt().getEpochSecond());
  }

  @Override
  public TransferCredential issueDownloadToken(String fileId, String userId) {
    FileDtos.DownloadTokenResponse resp =
        fileServiceClient
            .issueDownloadToken(new FileDtos.IssueDownloadTokenRequest(fileId, userId))
            .data();
    return new TransferCredential(resp.token(), resp.downloadUrl(), fileId, resp.expiresAt().getEpochSecond());
  }

  @Override
  public List<Map<String, Object>> readParsedRecords(String parsedDataFileId) {
    return fileServiceRestClient
        .get()
        .uri("/api/v1/files/{fileId}/stream", parsedDataFileId)
        .exchange(
            (req, resp) -> {
              List<Map<String, Object>> rows = new ArrayList<>();
              try (BufferedReader br =
                       new BufferedReader(
                           new InputStreamReader(resp.getBody(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                  if (!line.isBlank()) {
                    rows.add(objectMapper.readValue(line, MAP_TYPE));
                  }
                }
              }
              return rows;
            });
  }

  @Override
  public long consumeParsedRecords(
      String parsedDataFileId, java.util.function.Consumer<Map<String, Object>> rowConsumer) {
    java.util.Objects.requireNonNull(parsedDataFileId, "parsedDataFileId 不能为 null");
    java.util.Objects.requireNonNull(rowConsumer, "rowConsumer 不能为 null");

    Long processedCount =
        fileServiceRestClient
            .get()
            .uri("/api/v1/files/{fileId}/stream", parsedDataFileId)
            .exchange(
                (req, resp) -> {
                  if (resp.getStatusCode().isError()) {
                    throw new IllegalStateException(
                        "流式拉取解析文件失败: fileId="
                            + parsedDataFileId
                            + ", status="
                            + resp.getStatusCode());
                  }
                  long count = 0;
                  try (BufferedReader br =
                           new BufferedReader(
                               new InputStreamReader(resp.getBody(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                      if (!line.isBlank()) {
                        rowConsumer.accept(objectMapper.readValue(line, MAP_TYPE));
                        count++;
                      }
                    }
                  }
                  return count;
                });

    return java.util.Objects.requireNonNullElse(processedCount, 0L);
  }
}
