package com.alpha.system.notify.adapter;

import com.alpha.system.notify.port.NotifyStateStorePort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * 基于 Spring StringRedisTemplate 的分布式频控与验证码状态存储适配器。
 */
@Component
public class RedisNotifyStateStoreAdapter implements NotifyStateStorePort {

  private final StringRedisTemplate redis;

  public RedisNotifyStateStoreAdapter(StringRedisTemplate redis) {
    this.redis = redis;
  }

  @Override
  public void set(String key, String value, Duration ttl) {
    redis.opsForValue().set(key, value, ttl);
  }

  @Override
  public Optional<String> get(String key) {
    return Optional.ofNullable(redis.opsForValue().get(key));
  }

  @Override
  public void delete(String key) {
    redis.delete(key);
  }

  @Override
  public boolean setIfAbsent(String key, String value, Duration ttl) {
    return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, value, ttl));
  }

  @Override
  public long incrementWithTtl(String key, Duration ttl) {
    Long count = redis.opsForValue().increment(key);
    if (count != null && count == 1L) {
      redis.expire(key, ttl);
    }
    return count != null ? count : 1L;
  }
}
