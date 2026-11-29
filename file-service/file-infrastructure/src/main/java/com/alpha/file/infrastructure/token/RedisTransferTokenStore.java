package com.alpha.file.infrastructure.token;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.SystemException;
import com.alpha.file.domain.exception.FileError;
import com.alpha.file.domain.model.TransferToken;
import com.alpha.file.domain.port.TransferTokenStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Component
@ConditionalOnProperty(name = "file.token.store", havingValue = "redis", matchIfMissing = true)
public class RedisTransferTokenStore implements TransferTokenStore {

  private static final String KEY_PREFIX = "file:token:";
  private static final String COUNT_PREFIX = "file:token:cnt:";

  private static final DefaultRedisScript<String> CONSUME_SCRIPT = new DefaultRedisScript<>("""
      local cnt = tonumber(redis.call('GET', KEYS[2]))
      if not cnt or cnt <= 0 then
        return nil
      end
      local data = redis.call('GET', KEYS[1])
      if not data then
        return nil
      end
      if cnt == 1 then
        redis.call('DEL', KEYS[1], KEYS[2])
      else
        redis.call('DECR', KEYS[2])
      end
      return data
      """, String.class);

  private final StringRedisTemplate redis;
  private final ObjectMapper objectMapper;

  public RedisTransferTokenStore(StringRedisTemplate redis, ObjectMapper objectMapper) {
    this.redis = redis;
    this.objectMapper = objectMapper;
  }

  @Override
  public void save(TransferToken token) {
    try {
      Duration ttl = Duration.between(Instant.now(), token.expiresAt());
      if (ttl.isNegative() || ttl.isZero()) {
        throw new SystemException(FileError.TOKEN_STORE_FAILED).withLogDetail("Token TTL must be positive");
      }
      String json = objectMapper.writeValueAsString(token);
      redis.opsForValue().set(KEY_PREFIX + token.token(), json, ttl);
      redis.opsForValue().set(COUNT_PREFIX + token.token(), String.valueOf(token.maxCount()), ttl);
    } catch (Exception ex) {
      throw new SystemException(FileError.TOKEN_STORE_FAILED, ex);
    }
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
    String json = redis.execute(
        CONSUME_SCRIPT,
        List.of(KEY_PREFIX + tokenStr, COUNT_PREFIX + tokenStr));
    if (json == null) {
      throw new BusinessException(FileError.INVALID_TRANSFER_TOKEN);
    }
    try {
      TransferToken token = objectMapper.readValue(json, TransferToken.class);
      if (token.type() != expectedType) {
        throw new BusinessException(FileError.INVALID_TRANSFER_TOKEN);
      }
      return token;
    } catch (BusinessException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new SystemException(FileError.TOKEN_STORE_FAILED, ex);
    }
  }
}
