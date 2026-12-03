package com.alpha.file.application.service;

import com.alpha.file.application.port.FilePostProcessor;
import com.alpha.file.domain.model.FileObject;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

/**
 * 事务提交后监听文件上传完成事件，按策略链异步分发给对应的 FilePostProcessor，避免主事务未提交导致的竞态。
 */
@Component
public class FilePostProcessingListener {

  private final List<FilePostProcessor> processors;

  public FilePostProcessingListener(List<FilePostProcessor> processors) {
    this.processors = processors;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onFileUploadedAfterCommit(FileUploadedTxEvent event) {
    FileObject file = event.fileObject();
    for (FilePostProcessor processor : processors) {
      if (processor.supports(file)) {
        processor.process(file);
      }
    }
  }

  public record FileUploadedTxEvent(FileObject fileObject) {
  }
}
