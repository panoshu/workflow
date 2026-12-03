package com.alpha.core.captcha;

import java.util.Map;
import java.util.Optional;

/**
 * 人机挑战与通行令牌存储端口（生产环境由 Redis 原子命令实现，单测/无 Redis 环境自动降级内存实现）。
 */
public interface CaptchaStorePort {

  void saveChallenge(ChallengeRecord record, long ttlSeconds);

  Optional<ChallengeRecord> findChallenge(String challengeId);

  void deleteChallenge(String challengeId);

  int incrementAttempts(String challengeId, long ttlSeconds);

  void savePassToken(PassTokenRecord record, long ttlSeconds);

  /**
   * 原子性读取并销毁通行令牌（保证严格一次性消费，防并发重放）
   */
  Optional<PassTokenRecord> consumePassToken(String passToken);

  int incrementRiskCounter(String riskKey, long windowSeconds);

  record ChallengeRecord(
      String challengeId,
      String scene,
      String captchaType,
      String clientIp,
      Map<String, Object> secretData,
      int maxAttempts) {
  }

  record PassTokenRecord(String passToken, String scene, String clientIp) {
  }
}
