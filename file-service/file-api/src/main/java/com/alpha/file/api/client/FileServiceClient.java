package com.alpha.file.api.client;

import com.alpha.file.api.dto.FileDtos;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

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
