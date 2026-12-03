package com.alpha.file.domain.port;

import com.alpha.file.domain.model.FileId;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.model.FormParseTask;

import java.util.Optional;

public interface FileObjectRepository {

  void save(FileObject fileObject);

  Optional<FileObject> findById(FileId fileId);

  /**
   * 按内容摘要查询已存在的文件对象（用于 CAS 物理去重秒传）
   */
  default Optional<FileObject> findFirstBySha256(String sha256) {
    return Optional.empty();
  }

  /**
   * 保存或更新表单解析任务及拆单明细
   */
  default void saveParseTask(FormParseTask task) {
  }

  /**
   * 查询指定源文件的解析任务与拆单结果
   */
  default Optional<FormParseTask> findParseTask(String fileId) {
    return Optional.empty();
  }

  /**
   * 记录上传/下载传输审计流水
   */
  default void recordTransferAudit(String fileId, String action, String operatorId, boolean dedupHit) {
  }
}
