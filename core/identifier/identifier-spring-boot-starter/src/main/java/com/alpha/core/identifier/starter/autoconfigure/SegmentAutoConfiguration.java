package com.alpha.core.identifier.starter.autoconfigure;

import com.alpha.core.identifier.api.IdGenerationException;
import com.alpha.core.identifier.core.IdDefinitionRegistry;
import com.alpha.core.identifier.segment.JdbcSegmentAllocator;
import com.alpha.core.identifier.segment.SegmentIdSource;
import com.alpha.core.identifier.segment.SegmentIdStrategy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Clock;

@AutoConfiguration(
    after = IdAutoConfiguration.class,
    afterName = {
        "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        "org.springframework.boot.autoconfigure.jdbc.JdbcClientAutoConfiguration",
        "org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration"
    })
@ConditionalOnClass(name = "com.alpha.core.identifier.segment.SegmentIdStrategy")
@ConditionalOnProperty(
    prefix = "identifier.segment",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
public class SegmentAutoConfiguration {

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(
      name = {
          "com.alpha.core.identifier.segment.SegmentIdStrategy",
          "com.alpha.core.identifier.segment.JdbcSegmentAllocator",
          "org.springframework.jdbc.core.simple.JdbcClient",
          "org.springframework.transaction.support.TransactionTemplate"
      })
  @ConditionalOnBean(DataSource.class)
  @EnableConfigurationProperties(SegmentProperties.class)
  static class JdbcSegmentConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public SegmentIdSource foundationIdSegmentSource(
        DataSource dataSource,
        ObjectProvider<JdbcClient> jdbcClientProvider,
        ObjectProvider<TransactionTemplate> txTemplateProvider,
        ObjectProvider<PlatformTransactionManager> txManagerProvider,
        SegmentProperties properties) {

      properties.validate();

      // 优先直接复用 Spring Boot 容器中的 JdbcClient 和 TransactionTemplate；
      // 若不存在则在内部创建私有实例，绝不向 Spring 容器注册全局 JdbcClient/TransactionTemplate 抢占业务 Bean。
      JdbcClient jdbcClient =
          jdbcClientProvider.getIfAvailable(() -> JdbcClient.create(dataSource));

      TransactionTemplate txTemplate =
          txTemplateProvider.getIfAvailable(
              () -> {
                PlatformTransactionManager txManager =
                    txManagerProvider.getIfAvailable(
                        () -> new DataSourceTransactionManager(dataSource));
                return new TransactionTemplate(txManager);
              });

      return new SegmentIdSource(
          new JdbcSegmentAllocator(jdbcClient, txTemplate), properties.bufferCacheSize());
    }

    @Bean
    @ConditionalOnMissingBean(SegmentIdStrategy.class)
    public SegmentIdStrategy foundationIdSegmentStrategy(
        SegmentIdSource source,
        SegmentProperties properties,
        IdDefinitionRegistry registry,
        Clock clock) {
      try {
        return new SegmentIdStrategy(
            source,
            properties.step(),
            clock,
            properties.temporaryDefinitions(),
            registry.descriptors());
      } catch (IdGenerationException ex) {
        throw new IllegalStateException(
            "Failed to initialize SEGMENT ID strategy: " + ex.getMessage(), ex);
      }
    }

    @Bean
    @ConditionalOnMissingBean(SegmentSchemaValidator.class)
    public SegmentSchemaValidator foundationIdSegmentSchemaValidator(
        DataSource dataSource,
        ObjectProvider<JdbcClient> jdbcClientProvider,
        IdDefinitionRegistry registry,
        SegmentProperties properties) {
      JdbcClient jdbcClient =
          jdbcClientProvider.getIfAvailable(() -> JdbcClient.create(dataSource));
      return new SegmentSchemaValidator(jdbcClient, registry, properties);
    }
  }
}
