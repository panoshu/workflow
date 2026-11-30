package com.alpha.kernel.application.service;

import com.alpha.file.api.client.FileServiceClient;
import com.alpha.file.api.dto.FileDtos;
import com.alpha.file.api.dto.FileUsageDto;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 内核级通用文件步骤桥接服务：
 * 统一封装表单上传 Token、材料（含压缩包）上传 Token、文件下载 Token 与流式 NDJSON 数据拉取。
 */
@Service
public class KernelFileBridgeService {

  private final FileServiceClient fileServiceClient;
  private final RestClient fileServiceRestClient;
  private final ObjectMapper objectMapper;

  public KernelFileBridgeService(
      FileServiceClient fileServiceClient,
      @Qualifier("kernelFileRestClient") RestClient fileServiceRestClient,
      ObjectMapper objectMapper) {
    this.fileServiceClient = fileServiceClient;
    this.fileServiceRestClient = fileServiceRestClient;
    this.objectMapper = objectMapper;
  }

  public FileDtos.UploadTokenResponse issueFormUploadToken(
      String batchId, String bizType, String customerCode, String userId) {
    return fileServiceClient.issueUploadToken(new FileDtos.IssueUploadTokenRequest(
        bizType,
        Map.of("batchId", batchId, "customerCode", customerCode),
        userId,
        FileUsageDto.FORM,
        20 * 1024 * 1024L,
        List.of("xlsx", "xls"),
        1)).data();
  }

  public FileDtos.UploadTokenResponse issueMaterialUploadToken(
      String applyId, String bizType, String userId, int maxCount) {
    return fileServiceClient.issueUploadToken(new FileDtos.IssueUploadTokenRequest(
        bizType,
        Map.of("applyId", applyId),
        userId,
        FileUsageDto.GENERAL,
        50 * 1024 * 1024L,
        List.of("pdf", "jpg", "jpeg", "png", "zip"),
        Math.max(1, maxCount))).data();
  }

  public FileDtos.DownloadTokenResponse issueDownloadToken(String fileId, String userId) {
    return fileServiceClient.issueDownloadToken(new FileDtos.IssueDownloadTokenRequest(fileId, userId)).data();
  }

  public List<JsonNode> streamParsedRows(String parsedDataFileId) {
    return fileServiceRestClient.get()
        .uri("/api/v1/files/{fileId}/stream", parsedDataFileId)
        .exchange((req, resp) -> {
          List<JsonNode> rows = new ArrayList<>();
          try (BufferedReader br = new BufferedReader(new InputStreamReader(resp.getBody(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
              if (!line.isBlank()) {
                rows.add(objectMapper.readTree(line));
              }
            }
          }
          return rows;
        });
  }
}
