package com.alpha.core.identifier.stateless.autoconfigure;


import com.alpha.core.identifier.core.IdDefinitionRegistry;
import com.alpha.core.identifier.segment.JdbcSegmentAllocator;
import com.alpha.core.identifier.segment.SegmentIdSource;
import com.alpha.core.identifier.segment.SegmentIdStrategy;
import com.alpha.core.identifier.segment.TemporarySegmentDefinition;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.Map;

@AutoConfiguration(afterName = {
    "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@ConditionalOnClass(name = "com.alpha.core.identifier.segment.SegmentIdStrategy")
@ConditionalOnProperty(
    prefix = "foundation.id.segment",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true
)
public class SegmentAutoConfiguration {

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(name = {
      "com.alpha.core.identifier.segment.SegmentIdStrategy",
      "com.alpha.core.identifier.segment.SegmentIdSource",
      "com.alpha.core.identifier.segment.JdbcSegmentAllocator",
      "org.springframework.jdbc.core.simple.JdbcClient",
      "org.springframework.transaction.support.TransactionTemplate"
  })
  @ConditionalOnBean(javax.sql.DataSource.class)
  @EnableConfigurationProperties(SegmentProperties.class)
  static class JdbcConfiguration {

    @Bean
    @ConditionalOnMissingBean
    org.springframework.jdbc.core.simple.JdbcClient foundationIdJdbcClient(
        javax.sql.DataSource dataSource) {

      return org.springframework.jdbc.core.simple.JdbcClient.create(dataSource);
    }

    @Bean
    @ConditionalOnMissingBean(org.springframework.transaction.PlatformTransactionManager.class)
    org.springframework.transaction.PlatformTransactionManager foundationIdTransactionManager(
        javax.sql.DataSource dataSource) {

      return new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource);
    }

    @Bean
    @ConditionalOnMissingBean
    org.springframework.transaction.support.TransactionTemplate foundationIdTransactionTemplate(
        org.springframework.transaction.PlatformTransactionManager transactionManager) {

      return new org.springframework.transaction.support.TransactionTemplate(
          transactionManager
      );
    }

    @Bean
    @ConditionalOnMissingBean
    SegmentIdSource foundationIdSegmentSource(
        org.springframework.jdbc.core.simple.JdbcClient jdbcClient,
        org.springframework.transaction.support.TransactionTemplate transactionTemplate,
        SegmentProperties properties) {

      properties.validate();

      return new SegmentIdSource(
          new JdbcSegmentAllocator(jdbcClient, transactionTemplate),
          properties.bufferCacheSize()
      );
    }

    @Bean
    @ConditionalOnMissingBean(SegmentIdStrategy.class)
    SegmentIdStrategy foundationIdSegmentStrategy(
        SegmentIdSource source,
        SegmentProperties properties,
        IdDefinitionRegistry registry,
        Clock clock) {

      Map<String, TemporarySegmentDefinition> temporaryDefinitions =
          properties.temporaryDefinitions();

      return new SegmentIdStrategy(
          source,
          properties.step(),
          clock,
          temporaryDefinitions,
          registry.descriptors()
      );
    }

    @Bean
    @ConditionalOnMissingBean(SegmentSchemaValidator.class)
    SegmentSchemaValidator foundationIdSegmentSchemaValidator(
        org.springframework.jdbc.core.simple.JdbcClient jdbcClient,
        IdDefinitionRegistry registry,
        SegmentProperties properties) {

      return new SegmentSchemaValidator(
          jdbcClient,
          registry,
          properties
      );
    }
  }
}
