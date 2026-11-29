package com.alpha.file.api.dto;

public enum FileUsage {
  /** 普通附件 */
  GENERAL,
  /** 业务表单（上传后触发配置化 Excel 解析） */
  FORM,
  /** 衍生文件（解析后的 NDJSON、错误报告、模板生成的标准表单） */
  DERIVED
}
