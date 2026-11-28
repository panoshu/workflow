package com.alpha.core.identifier.starter.autoconfigure;

import com.alpha.core.identifier.ulid.UlidGenerator;
import com.alpha.core.identifier.ulid.UlidIdStrategy;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@AutoConfiguration(after = IdAutoConfiguration.class)
@ConditionalOnClass(name = "com.alpha.core.identifier.ulid.UlidIdStrategy")
public class UlidAutoConfiguration {

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(
      name = {
          "com.alpha.core.identifier.ulid.UlidIdStrategy",
          "com.alpha.core.identifier.ulid.UlidGenerator"
      })
  static class UlidConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public UlidGenerator foundationUlidGenerator() {
      return new UlidGenerator();
    }

    @Bean
    @ConditionalOnMissingBean
    public UlidIdStrategy foundationUlidStrategy(UlidGenerator generator) {
      return new UlidIdStrategy(generator);
    }
  }
}
