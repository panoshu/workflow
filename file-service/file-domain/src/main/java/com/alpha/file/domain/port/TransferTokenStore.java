package com.alpha.file.domain.port;

import com.alpha.file.domain.model.TransferToken;

public interface TransferTokenStore {

  void save(TransferToken token);

  TransferToken consumeUploadToken(String token);

  TransferToken consumeDownloadToken(String token);
}
