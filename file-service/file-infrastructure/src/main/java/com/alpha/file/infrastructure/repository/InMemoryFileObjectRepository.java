package com.alpha.file.infrastructure.repository;

import com.alpha.file.domain.model.FileId;
import com.alpha.file.domain.model.FileObject;
import com.alpha.file.domain.port.FileObjectRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Phase 1 兜底内存仓储（生产环境可替换为 JDBC/MyBatis/JPA 实现，业务代码无感）。
 */
@Repository
@ConditionalOnMissingBean(FileObjectRepository.class)
public class InMemoryFileObjectRepository implements FileObjectRepository {

  private final Map<String, FileObject> store = new ConcurrentHashMap<>();

  @Override
  public void save(FileObject fileObject) {
    store.put(fileObject.id().value(), fileObject);
  }

  @Override
  public Optional<FileObject> findById(FileId fileId) {
    return Optional.ofNullable(store.get(fileId.value()));
  }
}
