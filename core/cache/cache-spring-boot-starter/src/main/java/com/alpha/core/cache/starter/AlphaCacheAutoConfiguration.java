package com.alpha.core.cache.starter;

import com.alicp.jetcache.CacheManager;
import com.alicp.jetcache.support.DecodeFilter;
import com.alpha.core.cache.api.CacheClient;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@AutoConfiguration(afterName = "com.alicp.jetcache.autoconfigure.JetCacheAutoConfiguration")
@EnableConfigurationProperties(CacheProperties.class)
@ConditionalOnProperty(
    prefix = "alpha.cache",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
@ConditionalOnBean(CacheManager.class)
@RequiredArgsConstructor
public class AlphaCacheAutoConfiguration {

  private final CacheProperties properties;

  @PostConstruct
  public void registerDecodeFilterAllowList() {
    if (properties.allowPackages() != null && !properties.allowPackages().isEmpty()) {
      DecodeFilter.getDefault()
          .addAllowPatterns(properties.allowPackages().toArray(String[]::new));
    }
  }

  @Bean
  @ConditionalOnMissingBean(CacheClient.class)
  public CacheClient cacheClient(CacheManager cacheManager, CacheProperties properties) {
    return new JetCacheClientAdapter(cacheManager, properties);
  }
}
