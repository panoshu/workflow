package com.alpha.core.config.starter;

import com.alpha.core.cache.api.CacheClient;
import com.alpha.core.config.api.ConfigClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;

@AutoConfiguration(
    afterName = {
        "org.springframework.boot.autoconfigure.jdbc.JdbcClientAutoConfiguration",
        "com.alpha.core.cache.starter.AlphaCacheAutoConfiguration"
    })
@ConditionalOnBean(JdbcClient.class)
public class AlphaConfigAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean(ConfigClient.class)
  public ConfigClient configClient(
      JdbcClient jdbcClient,
      ObjectProvider<CacheClient> cacheClientProvider,
      ObjectMapper objectMapper) {
    return new JdbcCachedConfigClient(jdbcClient, cacheClientProvider.getIfAvailable(), objectMapper);
  }
}
