package com.alpha.file.infrastructure.token;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.SystemException;
import com.alpha.file.domain.exception.FileError;
import com.alpha.file.domain.model.TransferToken;
import com.alpha.file.domain.port.TransferTokenStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Component
@ConditionalOnProperty(name = "file.token.store", havingValue = "memory")
public class InMemoryTransferTokenStore implements TransferTokenStore {

  private record Entry(TransferToken token, AtomicInteger remaining) {}

  private final Map<String, Entry> store = new ConcurrentHashMap<>();

  @Override
  public void save(TransferToken token) {
    store.put(token.token(), new Entry(token, new AtomicInteger(token.maxCount())));
  }

  @Override
  public TransferToken consumeUploadToken(String token) {
    return consume(token, TransferToken.TokenType.UPLOAD);
  }

  @Override
  public TransferToken consumeDownloadToken(String token) {
    return consume(token, TransferToken.TokenType.DOWNLOAD);
  }

  private TransferToken consume(String tokenStr, TransferToken.TokenType expectedType) {
    Entry entry = store.get(tokenStr);
    if (entry == null || entry.token().expiresAt().isBefore(Instant.now()) || entry.token().type() != expectedType) {
      throw new BusinessException(FileError.INVALID_TRANSFER_TOKEN);
    }
    int left = entry.remaining().decrementAndGet();
    if (left < 0) {
      store.remove(tokenStr);
      throw new BusinessException(FileError.INVALID_TRANSFER_TOKEN);
    }
    if (left == 0) {
      store.remove(tokenStr);
    }
    return entry.token();
  }
}
