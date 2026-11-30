package com.alpha.core.cache.api;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 统一缓存门面（屏蔽底层 JetCache / Redis / Caffeine 实现细节）。
 * 业务代码只需在 application.yml 中声明 cacheName 对应的策略，即可直接按名称读写与加锁。
 */
public interface CacheClient {

  <V> Optional<V> get(String cacheName, String key, Class<V> valueType);

  /**
   * 批量读取缓存（自动过滤未命中项；适配器可重写为原生批量命令如 Redis MGET）。
   */
  default <V> Map<String, V> getAll(String cacheName, Set<String> keys, Class<V> valueType) {
    if (keys == null || keys.isEmpty()) {
      return Map.of();
    }
    Map<String, V> result = new LinkedHashMap<>(keys.size());
    for (String key : keys) {
      get(cacheName, key, valueType).ifPresent(val -> result.put(key, val));
    }
    return result;
  }

  /**
   * 读取缓存；未命中时执行 loader 加载并回填（是否缓存 null 由 YAML 中的 cacheNullValue 控制）。
   */
  <V> V getOrLoad(String cacheName, String key, Class<V> valueType, Supplier<V> loader);

  /**
   * 读取缓存；未命中时执行 loader 加载，并显式指定当 loader 返回 null 时是否缓存空值（防穿透）。
   */
  <V> V getOrLoad(
      String cacheName,
      String key,
      Class<V> valueType,
      Supplier<V> loader,
      boolean cacheNullWhenLoaderReturnNull);

  void put(String cacheName, String key, Object value);

  /**
   * 写入缓存并指定单条记录独立过期时间（覆盖 YAML 默认过期配置）。
   */
  default void put(String cacheName, String key, Object value, Duration ttl) {
    put(cacheName, key, value);
  }

  /**
   * 批量写入缓存（适配器可重写为原生批量命令如 Redis MSET）。
   */
  default void putAll(String cacheName, Map<String, ?> entries) {
    if (entries != null) {
      entries.forEach((k, v) -> put(cacheName, k, v));
    }
  }

  void evict(String cacheName, String key);

  /**
   * 批量驱逐缓存（适配器可重写为原生批量命令如 Redis DEL keys）。
   */
  default void evictAll(String cacheName, Set<String> keys) {
    if (keys != null) {
      keys.forEach(k -> evict(cacheName, k));
    }
  }

  /**
   * 非阻塞尝试获取锁并执行任务（LOCAL 模式下为 JVM 局部锁，REMOTE/BOTH 模式下为 Redis 分布式锁）。
   *
   * @return true 表示成功获取锁并执行完毕；false 表示锁已被占用未执行
   */
  boolean tryLockAndRun(String cacheName, String key, Duration lockExpire, Runnable action);
}
