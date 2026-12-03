package com.alpha.core.captcha.store;

import com.alpha.core.captcha.CaptchaStorePort;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Optional;

/**
 * 分布式 Redis 版人机挑战与通行令牌存储（使用 {@code getAndDelete} 保证通行令牌严格原子单次消费）。
 */
public class RedisCaptchaStoreAdapter implements CaptchaStorePort {

  private static final String PREFIX_CHALLENGE = "captcha:challenge:";
  private static final String PREFIX_ATTEMPT = "captcha:attempt:";
  private static final String PREFIX_PASS = "captcha:pass:";
  private static final String PREFIX_RISK = "captcha:risk:";

  private final StringRedisTemplate redis;
  private final ObjectMapper objectMapper;

  public RedisCaptchaStoreAdapter(StringRedisTemplate redis, ObjectMapper objectMapper) {
    this.redis = redis;
    this.objectMapper = objectMapper;
  }

  @Override
  public void saveChallenge(ChallengeRecord record, long ttlSeconds) {
    try {
      redis
          .opsForValue()
          .set(
              PREFIX_CHALLENGE + record.challengeId(),
              objectMapper.writeValueAsString(record),
              Duration.ofSeconds(ttlSeconds));
    } catch (Exception e) {
      throw new IllegalStateException("序列化人机挑战失败", e);
    }
  }

  @Override
  public Optional<ChallengeRecord> findChallenge(String challengeId) {
    String json = redis.opsForValue().get(PREFIX_CHALLENGE + challengeId);
    if (json == null || json.isBlank()) {
      return Optional.empty();
    }
    try {
      return Optional.of(objectMapper.readValue(json, ChallengeRecord.class));
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  @Override
  public void deleteChallenge(String challengeId) {
    redis.delete(PREFIX_CHALLENGE + challengeId);
    redis.delete(PREFIX_ATTEMPT + challengeId);
  }

  @Override
  public int incrementAttempts(String challengeId, long ttlSeconds) {
    String key = PREFIX_ATTEMPT + challengeId;
    Long val = redis.opsForValue().increment(key);
    if (val != null && val == 1L) {
      redis.expire(key, Duration.ofSeconds(ttlSeconds));
    }
    return val != null ? val.intValue() : 1;
  }

  @Override
  public void savePassToken(PassTokenRecord record, long ttlSeconds) {
    try {
      redis
          .opsForValue()
          .set(
              PREFIX_PASS + record.passToken(),
              objectMapper.writeValueAsString(record),
              Duration.ofSeconds(ttlSeconds));
    } catch (Exception e) {
      throw new IllegalStateException("序列化通行令牌失败", e);
    }
  }

  @Override
  public Optional<PassTokenRecord> consumePassToken(String passToken) {
    if (passToken == null || passToken.isBlank()) {
      return Optional.empty();
    }
    String json = redis.opsForValue().getAndDelete(PREFIX_PASS + passToken);
    if (json == null || json.isBlank()) {
      return Optional.empty();
    }
    try {
      return Optional.of(objectMapper.readValue(json, PassTokenRecord.class));
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  @Override
  public int incrementRiskCounter(String riskKey, long windowSeconds) {
    String key = PREFIX_RISK + riskKey;
    Long val = redis.opsForValue().increment(key);
    if (val != null && val == 1L) {
      redis.expire(key, Duration.ofSeconds(windowSeconds));
    }
    return val != null ? val.intValue() : 1;
  }
}
