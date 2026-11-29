package com.alpha.file.infrastructure.storage;

import com.alpha.core.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalDiskStorageAdapterTest {

  @TempDir
  Path tempDir;

  @Test
  void shouldPutGetAndDeleteFile() throws Exception {
    LocalDiskStorageAdapter adapter = new LocalDiskStorageAdapter(tempDir.toString());
    byte[] data = "hello-file-service".getBytes(StandardCharsets.UTF_8);

    adapter.put("test/2026/a.txt", new ByteArrayInputStream(data), data.length, "text/plain");
    try (InputStream in = adapter.get("test/2026/a.txt")) {
      assertThat(in.readAllBytes()).isEqualTo(data);
    }

    adapter.delete("test/2026/a.txt");
    assertThat(tempDir.resolve("test/2026/a.txt")).doesNotExist();
  }

  @Test
  void shouldRejectPathTraversal() {
    LocalDiskStorageAdapter adapter = new LocalDiskStorageAdapter(tempDir.toString());
    assertThatThrownBy(() -> adapter.get("../../etc/passwd"))
        .isInstanceOf(BusinessException.class);
  }
}
