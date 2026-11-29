package com.alpha.demo.web;

import com.alpha.core.web.api.ApiResult;
import com.alpha.demo.service.FileWorkflowDemoService;
import com.alpha.file.api.dto.FileDtos;
import com.alpha.file.api.dto.FileUsageDto;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/v1/demo/files")
@RequiredArgsConstructor
public class FileWorkflowDemoController {

  private final FileWorkflowDemoService service;

  @PostMapping("/upload-tokens")
  public ApiResult<FileDtos.UploadTokenResponse> issueUploadToken(
      @RequestParam(defaultValue = "ANNUITY_ENROLL") String bizType,
      @RequestParam(defaultValue = "000234") String customerCode,
      @RequestParam(defaultValue = "FORM") FileUsageDto usage,
      @RequestParam(defaultValue = "demo-user") String userId) {
    log.info("issueUploadToken");
    return ApiResult.success(service.applyUploadToken(bizType, customerCode, usage, userId));
  }

  @PostMapping("/{fileId}/download-tokens")
  public ApiResult<FileDtos.DownloadTokenResponse> issueDownloadToken(
      @PathVariable String fileId,
      @RequestParam(defaultValue = "demo-user") String userId) {
    return ApiResult.success(service.applyDownloadToken(fileId, userId));
  }

  @GetMapping("/{fileId}/metadata")
  public ApiResult<FileDtos.FileMetadataResponse> getMetadata(@PathVariable String fileId) {
    return ApiResult.success(service.getFileMetadata(fileId));
  }

  @GetMapping("/parsed/{parsedDataFileId}/rows")
  public ApiResult<List<JsonNode>> fetchParsedRows(@PathVariable String parsedDataFileId) {
    return ApiResult.success(service.fetchParsedRows(parsedDataFileId));
  }

  @PostMapping("/generate-standard")
  public ApiResult<FileDtos.FileGenerateResponse> generateStandard(@RequestBody FileDtos.FileGenerateRequest req) {
    return ApiResult.success(service.generateStandardForm(req));
  }
}
