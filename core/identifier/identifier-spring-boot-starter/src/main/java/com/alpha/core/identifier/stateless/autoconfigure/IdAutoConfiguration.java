package com.alpha.core.identifier.stateless.autoconfigure;


import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.identifier.api.IdStrategy;
import com.alpha.core.identifier.core.DispatchingIdGenerator;
import com.alpha.core.identifier.core.IdDefinitionRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.time.Clock;
import java.util.List;

@AutoConfiguration
@EnableConfigurationProperties(IdProperties.class)
public class IdAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  Clock foundationIdClock() {
    return Clock.systemDefaultZone();
  }

  @Bean
  @ConditionalOnMissingBean
  public IdDefinitionRegistry idDefinitionRegistry(
      IdProperties properties) {

    return IdDefinitionRegistry.from(
        IdDefinitionScanner.scan(properties.getScanPackages())
    );
  }

  @Bean
  @ConditionalOnMissingBean(IdGenerator.class)
  public IdGenerator idGenerator(IdDefinitionRegistry registry, List<IdStrategy>  idStrategies) {
    return new DispatchingIdGenerator(registry, idStrategies);
  }
}
