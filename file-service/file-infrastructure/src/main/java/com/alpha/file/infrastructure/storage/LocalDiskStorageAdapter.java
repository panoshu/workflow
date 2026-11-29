package com.alpha.file.infrastructure.storage;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.SystemException;
import com.alpha.file.domain.exception.FileError;
import com.alpha.file.domain.port.ObjectStoragePort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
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
      throw new SystemException(FileError.FILE_STORAGE_FAILED, ex).withContext("storageKey", storageKey);
    }
  }

  @Override
  public InputStream get(String storageKey) {
    Path target = resolveSafe(storageKey);
    try {
      return Files.newInputStream(target);
    } catch (IOException ex) {
      throw new SystemException(FileError.FILE_STORAGE_FAILED, ex).withContext("storageKey", storageKey);
    }
  }

  @Override
  public void delete(String storageKey) {
    Path target = resolveSafe(storageKey);
    try {
      Files.deleteIfExists(target);
    } catch (IOException ex) {
      throw new SystemException(FileError.FILE_STORAGE_FAILED, ex).withContext("storageKey", storageKey);
    }
  }

  private Path resolveSafe(String storageKey) {
    Path resolved = baseDir.resolve(storageKey).normalize();
    if (!resolved.startsWith(baseDir)) {
      throw new BusinessException(FileError.INVALID_STORAGE_KEY).withContext("storageKey", storageKey);
    }
    return resolved;
  }
}
