package com.alpha.core.cache.starter;

import com.alicp.jetcache.Cache;
import com.alicp.jetcache.CacheManager;
import com.alicp.jetcache.anno.CacheType;
import com.alicp.jetcache.template.QuickConfig;
import com.alpha.core.cache.api.CacheClient;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 基于 JetCache 2.8+ CacheManager 的 CacheClient 适配器。
 */
public class JetCacheClientAdapter implements CacheClient {

  private final CacheManager cacheManager;
  private final CacheProperties properties;
  private final Map<String, Cache<String, Object>> caches = new ConcurrentHashMap<>();

  public JetCacheClientAdapter(CacheManager cacheManager, CacheProperties properties) {
    this.cacheManager = Objects.requireNonNull(cacheManager, "cacheManager 不能为 null");
    this.properties = Objects.requireNonNull(properties, "properties 不能为 null");
  }

  @Override
  public <V> Optional<V> get(String cacheName, String key, Class<V> valueType) {
    Object val = resolveCache(cacheName).get(key);
    return Optional.ofNullable(valueType.cast(val));
  }

  @Override
  public <V> Map<String, V> getAll(String cacheName, Set<String> keys, Class<V> valueType) {
    if (keys == null || keys.isEmpty()) {
      return Collections.emptyMap();
    }
    Map<String, Object> rawMap = resolveCache(cacheName).getAll(keys);
    if (rawMap == null || rawMap.isEmpty()) {
      return Collections.emptyMap();
    }
    Map<String, V> typed = new LinkedHashMap<>(rawMap.size());
    rawMap.forEach(
        (k, v) -> {
          if (v != null) {
            typed.put(k, valueType.cast(v));
          }
        });
    return typed;
  }

  @Override
  public <V> V getOrLoad(String cacheName, String key, Class<V> valueType, Supplier<V> loader) {
    CacheProperties.CacheSpec spec = resolveSpec(cacheName);
    return getOrLoad(cacheName, key, valueType, loader, spec.cacheNullValue());
  }

  @Override
  public <V> V getOrLoad(
      String cacheName,
      String key,
      Class<V> valueType,
      Supplier<V> loader,
      boolean cacheNullWhenLoaderReturnNull) {
    Objects.requireNonNull(loader, "loader 不能为 null");
    Object val =
        resolveCache(cacheName)
            .computeIfAbsent(key, k -> loader.get(), cacheNullWhenLoaderReturnNull);
    return valueType.cast(val);
  }

  @Override
  public void put(String cacheName, String key, Object value) {
    resolveCache(cacheName).put(key, value);
  }

  @Override
  public void put(String cacheName, String key, Object value, Duration ttl) {
    Objects.requireNonNull(ttl, "ttl 不能为 null");
    resolveCache(cacheName).put(key, value, ttl.toMillis(), TimeUnit.MILLISECONDS);
  }

  @Override
  public void putAll(String cacheName, Map<String, ?> entries) {
    if (entries == null || entries.isEmpty()) {
      return;
    }
    resolveCache(cacheName).putAll(entries);
  }

  @Override
  public void evict(String cacheName, String key) {
    resolveCache(cacheName).remove(key);
  }

  @Override
  public void evictAll(String cacheName, Set<String> keys) {
    if (keys == null || keys.isEmpty()) {
      return;
    }
    resolveCache(cacheName).removeAll(keys);
  }

  @Override
  public boolean tryLockAndRun(String cacheName, String key, Duration lockExpire, Runnable action) {
    Objects.requireNonNull(lockExpire, "lockExpire 不能为 null");
    Objects.requireNonNull(action, "action 不能为 null");
    return resolveCache(cacheName)
        .tryLockAndRun(key, lockExpire.toMillis(), TimeUnit.MILLISECONDS, action);
  }

  private Cache<String, Object> resolveCache(String cacheName) {
    Objects.requireNonNull(cacheName, "cacheName 不能为 null");
    return caches.computeIfAbsent(
        cacheName,
        name -> {
          CacheProperties.CacheSpec spec = resolveSpec(name);
          CacheType cacheType =
              switch (spec.mode()) {
                case LOCAL -> CacheType.LOCAL;
                case REMOTE -> CacheType.REMOTE;
                case BOTH -> CacheType.BOTH;
              };

          String area =
              (spec.area() == null || spec.area().isBlank())
                  ? properties.defaultArea()
                  : spec.area();
          QuickConfig.Builder builder =
              QuickConfig.newBuilder(area, name + ":")
                  .cacheType(cacheType)
                  .expire(Duration.ofSeconds(spec.expireSeconds()))
                  .localLimit(spec.localLimit())
                  .syncLocal(spec.syncLocal())
                  .cacheNullValue(spec.cacheNullValue());

          if (spec.localExpireSeconds() > 0) {
            builder.localExpire(Duration.ofSeconds(spec.localExpireSeconds()));
          }

          return cacheManager.getOrCreateCache(builder.build());
        });
  }

  private CacheProperties.CacheSpec resolveSpec(String cacheName) {
    return properties.definitions() != null
        ? properties.definitions().getOrDefault(cacheName, defaultSpec())
        : defaultSpec();
  }

  private CacheProperties.CacheSpec defaultSpec() {
    return new CacheProperties.CacheSpec(
        properties.defaultArea(), CacheProperties.Mode.LOCAL, 300, 0, 1000, false, false);
  }
}
