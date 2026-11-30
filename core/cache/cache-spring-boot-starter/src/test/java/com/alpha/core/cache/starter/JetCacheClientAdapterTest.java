package com.alpha.core.cache.starter;

import com.alicp.jetcache.autoconfigure.JetCacheAutoConfiguration;
import com.alpha.core.cache.api.CacheClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class JetCacheClientAdapterTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  JetCacheAutoConfiguration.class, AlphaCacheAutoConfiguration.class))
          .withPropertyValues(
              "jetcache.statIntervalMinutes=0",
              "jetcache.areaInCacheName=false",
              "jetcache.local.default.type=caffeine",
              "jetcache.local.default.keyConvertor=fastjson2",
              "alpha.cache.enabled=true",
              "alpha.cache.default-area=default",
              "alpha.cache.allow-packages[0]=com.alpha.",
              "alpha.cache.definitions.form-profile.mode=LOCAL",
              "alpha.cache.definitions.form-profile.expire-seconds=60",
              "alpha.cache.definitions.form-profile.local-limit=100",
              "alpha.cache.definitions.form-profile.cache-null-value=true");

  @Test
  void shouldAutoConfigureAndSupportLoadBatchAndLock() {
    contextRunner.run(
        context -> {
          assertThat(context).hasSingleBean(CacheClient.class);
          CacheClient client = context.getBean(CacheClient.class);
          AtomicInteger loads = new AtomicInteger();

          // 1. 验证 getOrLoad 懒加载与命中
          String v1 =
              client.getOrLoad(
                  "form-profile",
                  "k1",
                  String.class,
                  () -> {
                    loads.incrementAndGet();
                    return "val-1";
                  });
          String v2 =
              client.getOrLoad(
                  "form-profile",
                  "k1",
                  String.class,
                  () -> {
                    loads.incrementAndGet();
                    return "val-2";
                  });

          assertThat(v1).isEqualTo("val-1");
          assertThat(v2).isEqualTo("val-1");
          assertThat(loads.get()).isEqualTo(1);

          // 2. 验证防穿透空值缓存（YAML 中已配置 cache-null-value=true）
          String n1 =
              client.getOrLoad(
                  "form-profile",
                  "missing-key",
                  String.class,
                  () -> {
                    loads.incrementAndGet();
                    return null;
                  });
          String n2 =
              client.getOrLoad(
                  "form-profile",
                  "missing-key",
                  String.class,
                  () -> {
                    loads.incrementAndGet();
                    return "should-not-reload";
                  });
          assertThat(n1).isNull();
          assertThat(n2).isNull();
          assertThat(loads.get()).isEqualTo(2);

          // 3. 验证批量读写与批量驱逐
          client.putAll("form-profile", Map.of("b1", "v1", "b2", "v2"));
          assertThat(client.getAll("form-profile", Set.of("b1", "b2", "b3"), String.class))
              .containsExactlyInAnyOrderEntriesOf(Map.of("b1", "v1", "b2", "v2"));

          client.evictAll("form-profile", Set.of("b1", "b2"));
          assertThat(client.get("form-profile", "b1", String.class)).isEmpty();

          // 4. 验证自定义单条 TTL 写入
          client.put("form-profile", "ttl-key", "temp", Duration.ofSeconds(30));
          assertThat(client.get("form-profile", "ttl-key", String.class)).contains("temp");

          // 5. 验证非阻塞锁
          AtomicInteger runs = new AtomicInteger();
          boolean executed =
              client.tryLockAndRun(
                  "form-profile", "lock-1", Duration.ofSeconds(5), runs::incrementAndGet);
          assertThat(executed).isTrue();
          assertThat(runs.get()).isEqualTo(1);
        });
  }
}
