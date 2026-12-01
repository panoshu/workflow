package com.alpha.file.application.port;

import com.alpha.file.domain.model.FileObject;

/**
 * 文件上传后置处理策略接口（开闭原则：新增 OCR、PDF 水印、病毒扫描等只需新增实现 Bean）。
 */
public interface FilePostProcessor {

  boolean supports(FileObject fileObject);

  void process(FileObject fileObject);
}
