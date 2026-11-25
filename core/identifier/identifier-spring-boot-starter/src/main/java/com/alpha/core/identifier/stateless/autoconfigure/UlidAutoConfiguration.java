package com.alpha.core.identifier.stateless.autoconfigure;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@AutoConfiguration
@ConditionalOnClass(name = "com.alpha.core.identifier.ulid.UlidIdStrategy")
public class UlidAutoConfiguration {

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(name = {
      "com.alpha.core.identifier.ulid.UlidIdStrategy",
      "com.alpha.core.identifier.ulid.UlidGenerator"
  })
  static class UlidConfiguration {

    @Bean
    @ConditionalOnMissingBean
    com.alpha.core.identifier.ulid.UlidGenerator foundationUlidGenerator() {
      return new com.alpha.core.identifier.ulid.UlidGenerator();
    }

    @Bean
    @ConditionalOnMissingBean
    com.alpha.core.identifier.ulid.UlidIdStrategy foundationUlidStrategy(
        com.alpha.core.identifier.ulid.UlidGenerator generator) {
      return new com.alpha.core.identifier.ulid.UlidIdStrategy(generator);
    }
  }
}
