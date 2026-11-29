package com.alpha.file.domain.port;

import java.io.InputStream;

public interface ObjectStoragePort {

  void put(String storageKey, InputStream inputStream, long contentLength, String contentType);

  InputStream get(String storageKey);

  void delete(String storageKey);
}
