package com.alpha.file.adapter.web;

import com.alpha.core.web.api.ApiResult;
import com.alpha.file.api.client.FileServiceClient;
import com.alpha.file.api.dto.FileDtos;
import com.alpha.file.api.dto.FileUsageDto;
import com.alpha.file.application.service.FileTransferService;
import com.alpha.file.application.service.FormGenerateService;
import com.alpha.file.application.service.FormParseService;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.model.FileUsage;
import com.alpha.file.domain.model.FormParseTask;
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
  private final FormGenerateService generateService;
  private final FormParseService parseService;
  private final long tokenTtlSeconds;

  public InternalFileController(
      FileTransferService transferService,
      FormGenerateService generateService,
      FormParseService parseService,
      @Value("${file.token.ttl-seconds:600}") long tokenTtlSeconds) {
    this.transferService = transferService;
    this.generateService = generateService;
    this.parseService = parseService;
    this.tokenTtlSeconds = tokenTtlSeconds;
  }

  @Override
  public ApiResult<FileDtos.UploadTokenResponse> issueUploadToken(FileDtos.IssueUploadTokenRequest req) {
    FileUsage usage = req.fileUsage() == null
        ? FileUsage.GENERAL
        : FileUsage.valueOf(req.fileUsage().name());
    TransferToken token = transferService.issueUploadToken(
        req.bizType(), req.bizContext(), req.userId(), usage,
        req.maxSizeBytes(), req.allowedExtensions(), req.maxCount(), tokenTtlSeconds);
    return ApiResult.success(new FileDtos.UploadTokenResponse(
        token.token(), "/public/v1/files/upload?token=" + token.token(), token.expiresAt()));
  }

  @Override
  public ApiResult<FileDtos.DownloadTokenResponse> issueDownloadToken(FileDtos.IssueDownloadTokenRequest req) {
    TransferToken token = transferService.issueDownloadToken(req.fileId(), req.userId(), tokenTtlSeconds);
    return ApiResult.success(new FileDtos.DownloadTokenResponse(
        token.token(), "/public/v1/files/download?token=" + token.token(), token.expiresAt()));
  }

  @Override
  public ApiResult<FileDtos.FileMetadataResponse> getMetadata(String fileId) {
    FileObject f = transferService.getMetadata(fileId);
    return ApiResult.success(new FileDtos.FileMetadataResponse(
        f.id().value(), f.originalFilename(), f.contentType(), f.size(), f.sha256(),
        FileUsageDto.valueOf(f.usage().name()), f.bizType(), f.bizContext(), f.createdAt()));
  }

  @Override
  public ApiResult<FileDtos.FormParseResultResponse> getParseResult(String fileId) {
    FormParseTask task = parseService.getParseResult(fileId);
    return ApiResult.success(new FileDtos.FormParseResultResponse(
        task.fileId(),
        task.bizType(),
        task.parseStatus(),
        task.totalRows(),
        task.errorCount(),
        task.splitCount(),
        task.errorReportFileId(),
        task.errorMessage(),
        task.startedAt(),
        task.finishedAt(),
        task.splits().stream()
            .map(s -> new FileDtos.ParseSplitItem(
                s.splitKey(), s.parsedDataFileId(), s.rowCount(), s.errorCount()))
            .toList()));
  }

  @GetMapping(value = "/{fileId}/stream", produces = "application/x-ndjson")
  public StreamingResponseBody streamNdjson(@PathVariable("fileId") String fileId) {
    return outputStream -> {
      try (InputStream in = transferService.openDownloadStream(fileId)) {
        in.transferTo(outputStream);
      }
    };
  }

  @Override
  public ApiResult<FileDtos.FileGenerateResponse> generateFromTemplate(FileDtos.FileGenerateRequest req) {
    FileObject generated = generateService.generateFromTemplate(
        req.bizType(), req.bizContext(), req.templateCode(), req.targetFormat(),
        req.outputFilename(), req.createdBy(), req.headerData(), req.detailRows());
    return ApiResult.success(new FileDtos.FileGenerateResponse(
        generated.id().value(), generated.originalFilename(), generated.size()));
  }
}
