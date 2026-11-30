package com.alpha.core.config.starter;

import com.alpha.core.cache.api.CacheClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

class JdbcCachedConfigClientTest {

  @Test
  void shouldLoadCacheUpdateAndEvictConfigAndDict() {
    DataSource ds =
        new org.springframework.jdbc.datasource.SimpleDriverDataSource(
            new org.h2.Driver(),
            "jdbc:h2:mem:testdb;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=false",
            "sa",
            "");
    org.springframework.jdbc.datasource.init.DatabasePopulatorUtils.execute(
        new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
            new org.springframework.core.io.ClassPathResource("schema/sys_config_schema.sql")),
        ds);
    JdbcClient jdbc = JdbcClient.create(ds);

    Map<String, Object> memCache = new ConcurrentHashMap<>();
    CacheClient fakeCache =
        new CacheClient() {
          @Override
          public <V> Optional<V> get(String name, String k, Class<V> t) {
            return Optional.ofNullable(t.cast(memCache.get(name + ":" + k)));
          }

          @Override
          public <V> Map<String, V> getAll(String name, Set<String> keys, Class<V> t) {
            Map<String, V> result = new LinkedHashMap<>();
            for (String k : keys) {
              get(name, k, t).ifPresent(v -> result.put(k, v));
            }
            return result;
          }

          @Override
          public <V> V getOrLoad(String name, String k, Class<V> t, Supplier<V> loader) {
            return getOrLoad(name, k, t, loader, false);
          }

          @Override
          public <V> V getOrLoad(
              String name,
              String k,
              Class<V> t,
              Supplier<V> loader,
              boolean cacheNullWhenLoaderReturnNull) {
            return t.cast(memCache.computeIfAbsent(name + ":" + k, key -> loader.get()));
          }

          @Override
          public void put(String name, String k, Object v) {
            if (v != null) {
              memCache.put(name + ":" + k, v);
            }
          }

          @Override
          public void put(String name, String k, Object v, Duration ttl) {
            put(name, k, v);
          }

          @Override
          public void putAll(String name, Map<String, ?> entries) {
            if (entries != null) {
              entries.forEach((k, v) -> put(name, k, v));
            }
          }

          @Override
          public void evict(String name, String k) {
            memCache.remove(name + ":" + k);
          }

          @Override
          public void evictAll(String name, Set<String> keys) {
            if (keys != null) {
              keys.forEach(k -> evict(name, k));
            }
          }

          @Override
          public boolean tryLockAndRun(
              String name, String k, Duration lockExpire, Runnable action) {
            action.run();
            return true;
          }
        };

    JdbcCachedConfigClient client = new JdbcCachedConfigClient(jdbc, fakeCache, new ObjectMapper());
    assertThat(client.isFeatureEnabled("feature.annuity.multi-plan-split.enabled", false)).isTrue();
    assertThat(client.getDictLabel("OPERATION_MODE", "SINGLE_TRUSTEE")).contains("单受托模式");

    // 实时修改后自动驱逐缓存并读到最新值
    client.putConfig("feature.annuity.multi-plan-split.enabled", "false", "关闭拆单");
    assertThat(client.isFeatureEnabled("feature.annuity.multi-plan-split.enabled", true)).isFalse();
  }
}
