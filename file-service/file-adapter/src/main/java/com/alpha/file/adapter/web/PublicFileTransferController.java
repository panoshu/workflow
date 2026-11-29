package com.alpha.file.adapter.web;

import com.alpha.core.web.api.ApiResult;
import com.alpha.file.application.service.FileTransferService;
import com.alpha.file.domain.model.FileObject;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/public/v1/files")
public class PublicFileTransferController {

  private final FileTransferService transferService;

  public PublicFileTransferController(FileTransferService transferService) {
    this.transferService = transferService;
  }

  @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ApiResult<UploadResult> upload(
      @RequestParam("token") String token,
      @RequestPart("file") MultipartFile file) throws IOException {
    try (InputStream in = file.getInputStream()) {
      FileObject saved = transferService.handleUpload(
          token, file.getOriginalFilename(), file.getContentType(), file.getSize(), in);
      return ApiResult.success(new UploadResult(saved.id().value(), saved.originalFilename(), saved.size()));
    }
  }

  @GetMapping("/download")
  public StreamingResponseBody download(@RequestParam("token") String token, HttpServletResponse response) {
    FileObject file = transferService.consumeDownloadToken(token);
    String encodedName = URLEncoder.encode(file.originalFilename(), StandardCharsets.UTF_8);
    response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encodedName);
    response.setContentType(file.contentType() != null ? file.contentType() : MediaType.APPLICATION_OCTET_STREAM_VALUE);
    response.setContentLengthLong(file.size());

    return outputStream -> {
      try (InputStream in = transferService.openDownloadStream(file.id().value())) {
        in.transferTo(outputStream);
      }
    };
  }

  public record UploadResult(String fileId, String filename, long size) {}
}
