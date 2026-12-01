package com.alpha.file.adapter.web;

import com.alpha.core.web.api.ApiResult;
import com.alpha.file.application.port.FormProfileAdminPort;
import com.alpha.file.application.service.FormProfileAdminService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.List;

/**
 * 表单解析与校验配置管理控制器（严格遵循 DDD 分层，仅依赖 file-application）。
 */
@RestController
@RequestMapping("/api/v1/files/parse-profiles")
public class FormProfileController {

  private final FormProfileAdminService adminService;

  public FormProfileController(FormProfileAdminService adminService) {
    this.adminService = adminService;
  }

  @GetMapping
  public ApiResult<List<FormProfileAdminPort.ProfileSpec>> listAll() {
    return ApiResult.success(adminService.listAll());
  }

  @GetMapping("/{profileKey}")
  public ApiResult<FormProfileAdminPort.ProfileSpec> getByKey(@PathVariable String profileKey) {
    return ApiResult.success(adminService.getByKey(profileKey));
  }

  @PostMapping
  public ApiResult<FormProfileAdminPort.ProfileSpec> create(@RequestBody FormProfileAdminPort.ProfileSpec profile) {
    return ApiResult.success(adminService.save(profile));
  }

  @PutMapping
  public ApiResult<FormProfileAdminPort.ProfileSpec> update(@RequestBody FormProfileAdminPort.ProfileSpec profile) {
    return ApiResult.success(adminService.save(profile));
  }

  @DeleteMapping("/{profileKey}")
  public ApiResult<Void> delete(@PathVariable String profileKey) {
    adminService.deleteByKey(profileKey);
    return ApiResult.success(null);
  }

  @PostMapping(value = "/test", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ApiResult<FormProfileAdminPort.ProfileTestResult> testWithUploadedForm(
      @RequestParam(value = "profileKey", required = false) String profileKey,
      @RequestParam(value = "bizType", required = false) String bizType,
      @RequestParam(value = "customerCode", required = false) String customerCode,
      @RequestPart("file") MultipartFile file) throws Exception {
    try (InputStream in = file.getInputStream()) {
      return ApiResult.success(adminService.testWithUploadedForm(
          profileKey, bizType, customerCode, file.getOriginalFilename(), in));
    }
  }
}
