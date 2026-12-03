package com.alpha.system.notify.port;

import java.time.Duration;
import java.util.Optional;

/**
 * 通知频控计数与验证码状态存储端口（隔离 Redis，便于纯单元测试内存运行）。
 */
public interface NotifyStateStorePort {

  void set(String key, String value, Duration ttl);

  Optional<String> get(String key);

  void delete(String key);

  boolean setIfAbsent(String key, String value, Duration ttl);

  long incrementWithTtl(String key, Duration ttl);
}
