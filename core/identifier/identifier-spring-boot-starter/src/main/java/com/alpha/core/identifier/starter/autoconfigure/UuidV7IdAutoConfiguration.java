package com.alpha.core.identifier.starter.autoconfigure;

import com.alpha.core.identifier.uuid.UuidV7Generator;
import com.alpha.core.identifier.uuid.UuidV7IdStrategy;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@AutoConfiguration(after = IdAutoConfiguration.class)
@ConditionalOnClass(name = "com.alpha.core.identifier.uuid.UuidV7IdStrategy")
public class UuidV7IdAutoConfiguration {

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(
      name = {
          "com.alpha.core.identifier.uuid.UuidV7Generator",
          "com.alpha.core.identifier.uuid.UuidV7IdStrategy"
      })
  static class UuidV7Configuration {

    @Bean
    @ConditionalOnMissingBean
    public UuidV7Generator foundationUuidV7Generator() {
      return new UuidV7Generator();
    }

    @Bean
    @ConditionalOnMissingBean
    public UuidV7IdStrategy foundationUuidV7Strategy(UuidV7Generator generator) {
      return new UuidV7IdStrategy(generator);
    }
  }
}
