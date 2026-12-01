package com.alpha.file.application.service;

import com.alpha.core.exception.BusinessException;
import com.alpha.file.application.port.FormProfileAdminPort;
import com.alpha.file.domain.exception.FileError;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.List;

/**
 * 表单解析与校验配置应用服务。
 */
@Service
public class FormProfileAdminService {

  private final FormProfileAdminPort port;

  public FormProfileAdminService(FormProfileAdminPort port) {
    this.port = port;
  }

  public List<FormProfileAdminPort.ProfileSpec> listAll() {
    return port.findAll();
  }

  public FormProfileAdminPort.ProfileSpec getByKey(String profileKey) {
    return port.findByKey(profileKey)
        .orElseThrow(() -> new BusinessException(FileError.PARSE_PROFILE_NOT_FOUND).withUserDetail(profileKey));
  }

  public FormProfileAdminPort.ProfileSpec save(FormProfileAdminPort.ProfileSpec profile) {
    return port.save(profile);
  }

  public void deleteByKey(String profileKey) {
    port.deleteByKey(profileKey);
  }

  public FormProfileAdminPort.ProfileTestResult testWithUploadedForm(
      String profileKey, String bizType, String customerCode, String filename, InputStream excelStream) {
    return port.testWithUploadedForm(profileKey, bizType, customerCode, filename, excelStream);
  }
}
