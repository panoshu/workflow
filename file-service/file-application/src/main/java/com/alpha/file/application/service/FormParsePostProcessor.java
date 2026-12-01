package com.alpha.file.application.service;

import com.alpha.file.application.port.FilePostProcessor;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.model.FileUsage;
import org.springframework.stereotype.Component;

/**
 * 表单文件后置处理器：仅处理 FileUsage.FORM 类型的文件，触发异步流式解析。
 */
@Component
public class FormParsePostProcessor implements FilePostProcessor {

  private final FormParseService formParseService;

  public FormParsePostProcessor(FormParseService formParseService) {
    this.formParseService = formParseService;
  }

  @Override
  public boolean supports(FileObject fileObject) {
    return fileObject.usage() == FileUsage.FORM;
  }

  @Override
  public void process(FileObject fileObject) {
    formParseService.parseAndPublishAsync(fileObject);
  }
}
