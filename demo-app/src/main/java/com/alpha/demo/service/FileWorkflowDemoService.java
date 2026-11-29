package com.alpha.demo.service;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.WithBusinessId;
import com.alpha.core.web.api.ApiResult;
import com.alpha.demo.domain.ApplyAggregate;
import com.alpha.demo.domain.ApplyId;
import com.alpha.demo.domain.BatchId;
import com.alpha.file.api.client.FileServiceClient;
import com.alpha.file.api.dto.FileDtos;
import com.alpha.file.api.dto.FileUsageDto;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class FileWorkflowDemoService {

  private final FileServiceClient fileServiceClient;
  private final RestClient fileServiceRestClient;
  private final ObjectMapper objectMapper;
  private final IdGenerator idGenerator;
  private final DomainEventPublisher domainEventPublisher;

  public FileDtos.UploadTokenResponse applyUploadToken(String bizType, String customerCode, FileUsageDto usage, String userId) {
    log.info("applyUploadToken, start call fileServiceClient.issueUploadToken");
    ApiResult<FileDtos.UploadTokenResponse> res = fileServiceClient.issueUploadToken(
        new FileDtos.IssueUploadTokenRequest(
            bizType,
            Map.of("customerCode", customerCode),
            userId,
            usage,
            10 * 1024 * 1024L,
            usage == FileUsageDto.FORM ? List.of("xlsx") : List.of("pdf", "png", "xlsx"),
            1));
    return res.data();
  }

  public FileDtos.DownloadTokenResponse applyDownloadToken(String fileId, String userId) {
    log.info("applyDownloadToken, start call fileServiceClient.issueDownloadToken");
    return fileServiceClient.issueDownloadToken(new FileDtos.IssueDownloadTokenRequest(fileId, userId)).data();
  }

  public FileDtos.FileMetadataResponse getFileMetadata(String fileId) {
    log.info("getFileMetadata, start call fileServiceClient.getMetadata");
    return fileServiceClient.getMetadata(fileId).data();
  }

  public List<JsonNode> fetchParsedRows(String parsedDataFileId) {
    log.info("fetchParsedRows, start call fileServiceRestClient.get");
    return fileServiceRestClient.get()
        .uri("/api/v1/files/{fileId}/stream", parsedDataFileId)
        .exchange((req, resp) -> {
          List<JsonNode> records = new ArrayList<>();
          try (BufferedReader reader = new BufferedReader(new InputStreamReader(resp.getBody(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
              if (!line.isBlank()) {
                records.add(objectMapper.readTree(line));
              }
            }
          }
          return records;
        });
  }

  public FileDtos.FileGenerateResponse generateStandardForm(FileDtos.FileGenerateRequest request) {
    log.info("generateStandardForm, start call fileServiceClient.generateFromTemplate");
    return fileServiceClient.generateFromTemplate(request).data();
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId(value = "#sourceFileId")
  public ApplyId createApplyFromParsedForm(String sourceFileId, String planCode, int rowCount) {
    log.info("createApplyFromParsedForm, start create apply from parsed form");
    BatchId batchId = new BatchId(sourceFileId);
    ApplyId applyId = idGenerator.nextId(ApplyId.class);
    ApplyAggregate apply = ApplyAggregate.create(applyId, batchId, planCode);
    domainEventPublisher.publishFrom(apply);
    return applyId;
  }
}
