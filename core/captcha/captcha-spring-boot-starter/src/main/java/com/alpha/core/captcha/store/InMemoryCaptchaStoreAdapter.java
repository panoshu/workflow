package com.alpha.core.captcha.store;

import com.alpha.core.captcha.CaptchaStorePort;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 内存版人机挑战与通行令牌存储（用于单元测试及未启用 Redis 的轻量环境）。
 */
public class InMemoryCaptchaStoreAdapter implements CaptchaStorePort {

  private final Map<String, Expiring<ChallengeRecord>> challenges = new ConcurrentHashMap<>();
  private final Map<String, AtomicInteger> attempts = new ConcurrentHashMap<>();
  private final Map<String, Expiring<PassTokenRecord>> passTokens = new ConcurrentHashMap<>();
  private final Map<String, Expiring<AtomicInteger>> riskCounters = new ConcurrentHashMap<>();

  @Override
  public void saveChallenge(ChallengeRecord record, long ttlSeconds) {
    challenges.put(
        record.challengeId(), new Expiring<>(record, Instant.now().plusSeconds(ttlSeconds)));
  }

  @Override
  public Optional<ChallengeRecord> findChallenge(String challengeId) {
    Expiring<ChallengeRecord> entry = challenges.get(challengeId);
    if (entry == null || entry.expired()) {
      challenges.remove(challengeId);
      return Optional.empty();
    }
    return Optional.of(entry.value());
  }

  @Override
  public void deleteChallenge(String challengeId) {
    challenges.remove(challengeId);
    attempts.remove(challengeId);
  }

  @Override
  public int incrementAttempts(String challengeId, long ttlSeconds) {
    return attempts.computeIfAbsent(challengeId, k -> new AtomicInteger(0)).incrementAndGet();
  }

  @Override
  public void savePassToken(PassTokenRecord record, long ttlSeconds) {
    passTokens.put(
        record.passToken(), new Expiring<>(record, Instant.now().plusSeconds(ttlSeconds)));
  }

  @Override
  public Optional<PassTokenRecord> consumePassToken(String passToken) {
    if (passToken == null || passToken.isBlank()) {
      return Optional.empty();
    }
    Expiring<PassTokenRecord> removed = passTokens.remove(passToken);
    if (removed == null || removed.expired()) {
      return Optional.empty();
    }
    return Optional.of(removed.value());
  }

  @Override
  public int incrementRiskCounter(String riskKey, long windowSeconds) {
    Expiring<AtomicInteger> entry =
        riskCounters.compute(
            riskKey,
            (k, existing) -> {
              if (existing == null || existing.expired()) {
                return new Expiring<>(
                    new AtomicInteger(0), Instant.now().plusSeconds(windowSeconds));
              }
              return existing;
            });
    return entry.value().incrementAndGet();
  }

  private record Expiring<T>(T value, Instant expiresAt) {
    boolean expired() {
      return Instant.now().isAfter(expiresAt);
    }
  }
}
