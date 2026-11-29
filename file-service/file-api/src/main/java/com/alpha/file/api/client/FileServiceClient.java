package com.alpha.file.api.client;

import com.alpha.file.api.dto.FileDtos;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/**
 * 文件服务内部 HTTP Interface 契约（供业务服务直接声明为声明式客户端）。
 */
@HttpExchange("/api/v1/files")
public interface FileServiceClient {

  @PostExchange("/upload-tokens")
  FileDtos.UploadTokenResponse issueUploadToken(@RequestBody FileDtos.IssueUploadTokenRequest request);

  @PostExchange("/download-tokens")
  FileDtos.DownloadTokenResponse issueDownloadToken(@RequestBody FileDtos.IssueDownloadTokenRequest request);

  @GetExchange("/{fileId}")
  FileDtos.FileMetadataResponse getMetadata(@PathVariable("fileId") String fileId);

  @PostExchange("/generate")
  FileDtos.FileGenerateResponse generateFromTemplate(@RequestBody FileDtos.FileGenerateRequest request);
}
