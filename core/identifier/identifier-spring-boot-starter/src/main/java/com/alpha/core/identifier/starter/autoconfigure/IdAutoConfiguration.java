package com.alpha.core.identifier.starter.autoconfigure;

import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.identifier.api.IdStrategy;
import com.alpha.core.identifier.core.DispatchingIdGenerator;
import com.alpha.core.identifier.core.IdDefinitionRegistry;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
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
  public Clock foundationIdClock() {
    return Clock.systemDefaultZone();
  }

  @Bean
  @ConditionalOnMissingBean
  public IdDefinitionRegistry idDefinitionRegistry(
      IdProperties properties, BeanFactory beanFactory) {
    List<String> configuredPackages = properties.scanPackages();
    boolean explicit = !configuredPackages.isEmpty();

    List<String> targetPackages = configuredPackages;
    if (!explicit && AutoConfigurationPackages.has(beanFactory)) {
      targetPackages = AutoConfigurationPackages.get(beanFactory);
    }

    return IdDefinitionRegistry.from(IdDefinitionScanner.scan(targetPackages, explicit));
  }

  @Bean
  @ConditionalOnMissingBean(IdGenerator.class)
  public IdGenerator idGenerator(IdDefinitionRegistry registry, List<IdStrategy> idStrategies) {
    return new DispatchingIdGenerator(registry, idStrategies);
  }
}
