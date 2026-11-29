package com.alpha.file.adapter.web;

import com.alpha.file.api.client.FileServiceClient;
import com.alpha.file.api.dto.FileDtos;
import com.alpha.file.application.service.FileTransferService;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.model.TransferToken;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.InputStream;

@RestController
public class InternalFileController implements FileServiceClient {

  private final FileTransferService transferService;
  private final long tokenTtlSeconds;

  public InternalFileController(
      FileTransferService transferService,
      @Value("${file.token.ttl-seconds:600}") long tokenTtlSeconds) {
    this.transferService = transferService;
    this.tokenTtlSeconds = tokenTtlSeconds;
  }

  @Override
  public FileDtos.UploadTokenResponse issueUploadToken(FileDtos.IssueUploadTokenRequest req) {
    TransferToken token = transferService.issueUploadToken(
        req.bizType(), req.bizContext(), req.userId(), req.fileUsage(),
        req.maxSizeBytes(), req.allowedExtensions(), req.maxCount(), tokenTtlSeconds);
    return new FileDtos.UploadTokenResponse(
        token.token(), "/public/v1/files/upload?token=" + token.token(), token.expiresAt());
  }

  @Override
  public FileDtos.DownloadTokenResponse issueDownloadToken(FileDtos.IssueDownloadTokenRequest req) {
    TransferToken token = transferService.issueDownloadToken(req.fileId(), req.userId(), tokenTtlSeconds);
    return new FileDtos.DownloadTokenResponse(
        token.token(), "/public/v1/files/download?token=" + token.token(), token.expiresAt());
  }

  @Override
  public FileDtos.FileMetadataResponse getMetadata(String fileId) {
    FileObject f = transferService.getMetadata(fileId);
    return new FileDtos.FileMetadataResponse(
        f.id().value(), f.originalFilename(), f.contentType(), f.size(), f.sha256(),
        f.usage(), f.bizType(), f.bizContext(), f.createdAt());
  }

  @GetMapping(value = "/api/v1/files/{fileId}/stream", produces = "application/x-ndjson")
  public StreamingResponseBody streamNdjson(@PathVariable("fileId") String fileId) {
    return outputStream -> {
      try (InputStream in = transferService.openDownloadStream(fileId)) {
        in.transferTo(outputStream);
      }
    };
  }

  @Override
  public FileDtos.FileGenerateResponse generateFromTemplate(FileDtos.FileGenerateRequest request) {
    throw new UnsupportedOperationException("Phase 1 下一步接入 Fesod withTemplate 与 PdfGeneratorPort");
  }
}
