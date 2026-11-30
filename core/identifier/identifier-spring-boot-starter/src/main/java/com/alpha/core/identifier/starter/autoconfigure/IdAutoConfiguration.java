package com.alpha.core.identifier.starter.autoconfigure;

import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.identifier.api.IdStrategy;
import com.alpha.core.identifier.core.DispatchingIdGenerator;
import com.alpha.core.identifier.core.IdDefinitionRegistry;
import org.springframework.beans.factory.BeanClassLoaderAware;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.lang.NonNull;

import java.time.Clock;
import java.util.List;

@AutoConfiguration
@EnableConfigurationProperties(IdProperties.class)
public class IdAutoConfiguration implements BeanClassLoaderAware {

  private ClassLoader beanClassLoader;

  private static List<String> resolveAutoConfigurationPackages(BeanFactory beanFactory) {
    if (AutoConfigurationPackages.has(beanFactory)) {
      return AutoConfigurationPackages.get(beanFactory);
    }
    return List.of();
  }

  @Override
  public void setBeanClassLoader(@NonNull ClassLoader classLoader) {
    this.beanClassLoader = classLoader;
  }

  @Bean
  @ConditionalOnMissingBean
  public Clock foundationIdClock() {
    return Clock.systemDefaultZone();
  }

  @Bean
  @ConditionalOnMissingBean
  public IdDefinitionRegistry idDefinitionRegistry(
      IdProperties properties, BeanFactory beanFactory) {
    List<String> configuredPackages =
        properties.scanPackages().stream()
            .filter(pkg -> pkg != null && !pkg.isBlank())
            .map(String::trim)
            .distinct()
            .toList();

    boolean explicitConfigured = !configuredPackages.isEmpty();
    List<String> targetPackages =
        explicitConfigured
            ? configuredPackages
            : resolveAutoConfigurationPackages(beanFactory);

    List<Class<?>> idTypes =
        IdDefinitionScanner.scan(targetPackages, explicitConfigured, beanClassLoader);
    return IdDefinitionRegistry.from(idTypes);
  }

  @Bean
  @ConditionalOnMissingBean(IdGenerator.class)
  public IdGenerator idGenerator(IdDefinitionRegistry registry, List<IdStrategy> idStrategies) {
    return new DispatchingIdGenerator(registry, idStrategies);
  }
}
