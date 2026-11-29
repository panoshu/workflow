package com.alpha.file.infrastructure.storage;

import com.alpha.file.domain.port.ObjectStoragePort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

@Component
@ConditionalOnProperty(name = "file.storage.type", havingValue = "local", matchIfMissing = true)
public class LocalDiskStorageAdapter implements ObjectStoragePort {

  private final Path baseDir;

  public LocalDiskStorageAdapter(@Value("${file.storage.local.base-dir:/data/file-service/storage}") String baseDir) {
    this.baseDir = Path.of(baseDir).toAbsolutePath().normalize();
  }

  @Override
  public void put(String storageKey, InputStream inputStream, long contentLength, String contentType) {
    Path target = resolveSafe(storageKey);
    try {
      Files.createDirectories(target.getParent());
      Files.copy(inputStream, target, StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException ex) {
      throw new UncheckedIOException("写入本地文件失败: " + storageKey, ex);
    }
  }

  @Override
  public InputStream get(String storageKey) {
    Path target = resolveSafe(storageKey);
    try {
      return Files.newInputStream(target);
    } catch (IOException ex) {
      throw new UncheckedIOException("读取本地文件失败: " + storageKey, ex);
    }
  }

  @Override
  public void delete(String storageKey) {
    Path target = resolveSafe(storageKey);
    try {
      Files.deleteIfExists(target);
    } catch (IOException ex) {
      throw new UncheckedIOException("删除本地文件失败: " + storageKey, ex);
    }
  }

  private Path resolveSafe(String storageKey) {
    Path resolved = baseDir.resolve(storageKey).normalize();
    if (!resolved.startsWith(baseDir)) {
      throw new IllegalArgumentException("非法存储路径: " + storageKey);
    }
    return resolved;
  }
}
