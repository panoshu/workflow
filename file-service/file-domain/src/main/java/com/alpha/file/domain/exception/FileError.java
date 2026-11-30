package com.alpha.file.domain.exception;

import com.alpha.core.exception.ErrorDefinition;

public enum FileError implements ErrorDefinition {
  FILE_NOT_FOUND("FILE_0001", "文件不存在"),
  INVALID_TRANSFER_TOKEN("FILE_0002", "上传或下载令牌无效、已过期或次数已用尽"),
  FILE_TOO_LARGE("FILE_0003", "文件大小超出限制"),
  FILE_TYPE_NOT_ALLOWED("FILE_0004", "不支持的文件类型"),
  FILE_UPLOAD_FAILED("FILE_0005", "文件上传处理失败"),
  PARSE_PROFILE_NOT_FOUND("FILE_0006", "未找到匹配的表单解析配置"),
  TEMPLATE_NOT_FOUND("FILE_0007", "未找到指定的表单模板"),
  UNSUPPORTED_TARGET_FORMAT("FILE_0008", "不支持的目标生成格式"),
  INVALID_STORAGE_KEY("FILE_0009", "非法存储路径"),
  FILE_STORAGE_FAILED("FILE_1001", "文件存储读写失败"),
  TOKEN_STORE_FAILED("FILE_1002", "传输令牌读写失败"),
  FORM_PARSE_FAILED("FILE_1003", "表单解析失败"),
  FORM_GENERATE_FAILED("FILE_1004", "模板文件生成失败"),
  SERIALIZATION_FAILED("FILE_1005", "数据序列化失败");

  private final String code;
  private final String message;

  FileError(String code, String message) {
    this.code = code;
    this.message = message;
  }

  @Override
  public String code() {
    return code;
  }

  @Override
  public String message() {
    return message;
  }
}
