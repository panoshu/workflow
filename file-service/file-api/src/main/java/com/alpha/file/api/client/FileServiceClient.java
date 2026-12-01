package com.alpha.file.api.client;

import com.alpha.core.web.api.ApiResult;
import com.alpha.file.api.dto.FileDtos;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

@HttpExchange("/api/v1/files")
public interface FileServiceClient {

  @PostExchange("/upload-tokens")
  ApiResult<FileDtos.UploadTokenResponse> issueUploadToken(@RequestBody FileDtos.IssueUploadTokenRequest request);

  @PostExchange("/download-tokens")
  ApiResult<FileDtos.DownloadTokenResponse> issueDownloadToken(@RequestBody FileDtos.IssueDownloadTokenRequest request);

  @GetExchange("/{fileId}")
  ApiResult<FileDtos.FileMetadataResponse> getMetadata(@PathVariable("fileId") String fileId);

  @GetExchange("/{fileId}/parse-result")
  ApiResult<FileDtos.FormParseResultResponse> getParseResult(@PathVariable("fileId") String fileId);

  @PostExchange("/generate")
  ApiResult<FileDtos.FileGenerateResponse> generateFromTemplate(@RequestBody FileDtos.FileGenerateRequest request);
}
