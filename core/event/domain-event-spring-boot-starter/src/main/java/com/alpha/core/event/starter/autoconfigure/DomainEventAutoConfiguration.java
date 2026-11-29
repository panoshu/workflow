package com.alpha.core.event.starter.autoconfigure;

import com.alpha.core.event.api.DomainEventHandler;
import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.event.starter.outbox.DomainEventTypeResolver;
import com.alpha.core.event.starter.outbox.OutboxDomainEventPublisher;
import com.alpha.core.event.starter.outbox.OutboxRelayScheduler;
import com.alpha.core.event.starter.outbox.OutboxRepository;
import com.alpha.core.event.starter.transport.EventTransport;
import com.alpha.core.event.starter.transport.InProcessOrderedEventTransport;
import com.alpha.core.event.starter.transport.RocketMqEventConsumerSupport;
import com.alpha.core.event.starter.transport.RocketMqOrderedEventTransport;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.starter.autoconfigure.ObservabilityAutoConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.JdbcClientAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

@AutoConfiguration(
    after = {JdbcClientAutoConfiguration.class, ObservabilityAutoConfiguration.class},
    afterName = "org.apache.rocketmq.spring.autoconfigure.RocketMQAutoConfiguration"
)
@EnableScheduling
@EnableConfigurationProperties(DomainEventProperties.class)
@ConditionalOnProperty(
    prefix = "alpha.domain-event",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
@ConditionalOnBean(JdbcClient.class)
public class DomainEventAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  public DomainEventTypeResolver domainEventTypeResolver() {
    return new DomainEventTypeResolver(Map.of());
  }

  @Bean
  @ConditionalOnMissingBean
  public OutboxRepository outboxRepository(
      JdbcClient jdbcClient,
      NamedParameterJdbcTemplate namedJdbcTemplate,
      PlatformTransactionManager transactionManager) {
    return new OutboxRepository(
        jdbcClient, namedJdbcTemplate, new TransactionTemplate(transactionManager));
  }

  @Bean(name = "domainEventRelayExecutor")
  @ConditionalOnMissingBean(name = "domainEventRelayExecutor")
  public Executor domainEventRelayExecutor(
      DomainEventProperties properties,
      ObjectProvider<TaskDecorator> taskDecoratorProvider) {
    TaskDecorator decorator = taskDecoratorProvider.getIfAvailable();
    if (properties.outbox().virtualThreads()) {
      Executor vtExecutor = Executors.newVirtualThreadPerTaskExecutor();
      return decorator == null ? vtExecutor : runnable -> vtExecutor.execute(decorator.decorate(runnable));
    }
    int threads = properties.outbox().relayThreads();
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(threads);
    executor.setMaxPoolSize(threads);
    executor.setQueueCapacity(1000);
    executor.setThreadNamePrefix("event-relay-");
    if (decorator != null) {
      executor.setTaskDecorator(decorator);
    }
    executor.initialize();
    return executor;
  }

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(RocketMQTemplate.class)
  @ConditionalOnBean(RocketMQTemplate.class)
  @ConditionalOnProperty(
      prefix = "alpha.domain-event.rocketmq",
      name = "enabled",
      havingValue = "true",
      matchIfMissing = true)
  static class RocketMqEventTransportConfiguration {

    @Bean
    @ConditionalOnMissingBean(EventTransport.class)
    public EventTransport rocketMqOrderedEventTransport(
        List<DomainEventHandler<?>> handlers,
        OutboxRepository outboxRepository,
        PlatformTransactionManager transactionManager,
        RocketMQTemplate rocketMQTemplate,
        DomainEventProperties properties) {
      var inProcess =
          new InProcessOrderedEventTransport(
              handlers, outboxRepository, new TransactionTemplate(transactionManager));
      var mqProps = properties.rocketmq();
      return new RocketMqOrderedEventTransport(
          inProcess, rocketMQTemplate, mqProps.topicMappings(), mqProps.sendTimeoutMs());
    }

    @Bean
    @ConditionalOnMissingBean
    public RocketMqEventConsumerSupport rocketMqEventConsumerSupport(
        BusinessIdContext businessIdContext,
        OutboxRepository outboxRepository,
        PlatformTransactionManager transactionManager) {
      return new RocketMqEventConsumerSupport(
          businessIdContext, outboxRepository, new TransactionTemplate(transactionManager));
    }
  }


  @Bean
  @ConditionalOnMissingBean
  public EventTransport inProcessOrderedEventTransport(
      List<DomainEventHandler<?>> handlers,
      OutboxRepository outboxRepository,
      PlatformTransactionManager transactionManager) {
    return new InProcessOrderedEventTransport(
        handlers, outboxRepository, new TransactionTemplate(transactionManager));
  }

  @Bean
  @ConditionalOnMissingBean
  public OutboxRelayScheduler outboxRelayScheduler(
      OutboxRepository outboxRepository,
      EventTransport eventTransport,
      ObjectMapper objectMapper,
      BusinessIdContext businessIdContext,
      DomainEventTypeResolver domainEventTypeResolver,
      Executor domainEventRelayExecutor,
      DomainEventProperties properties) {
    var outbox = properties.outbox();
    return new OutboxRelayScheduler(
        outboxRepository,
        eventTransport,
        objectMapper,
        businessIdContext,
        domainEventTypeResolver,
        domainEventRelayExecutor,
        outbox.batchSize(),
        outbox.maxRetries(),
        Duration.ofMillis(outbox.baseBackoffMs()),
        Duration.ofMillis(outbox.lockLeaseMs()),
        outbox.retentionDays());
  }

  @Bean
  @ConditionalOnMissingBean
  public DomainEventPublisher domainEventPublisher(
      OutboxRepository outboxRepository,
      ObjectMapper objectMapper,
      BusinessIdContext businessIdContext,
      OutboxRelayScheduler relayScheduler,
      DomainEventTypeResolver domainEventTypeResolver) {
    return new OutboxDomainEventPublisher(
        outboxRepository,
        objectMapper,
        businessIdContext,
        relayScheduler,
        domainEventTypeResolver);
  }
}
