package com.alpha.core.event.starter.autoconfigure;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.event.starter.outbox.DomainEventTypeResolver;
import com.alpha.core.event.starter.outbox.OutboxRelayScheduler;
import com.alpha.core.event.starter.outbox.OutboxRepository;
import com.alpha.core.event.starter.transport.EventTransport;
import com.alpha.core.event.starter.transport.InProcessOrderedEventTransport;
import com.alpha.core.event.starter.transport.RocketMqEventConsumerSupport;
import com.alpha.core.event.starter.transport.RocketMqOrderedEventTransport;
import com.alpha.core.observability.starter.autoconfigure.ObservabilityAutoConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@DisplayName("DomainEventAutoConfiguration 自动装配条件测试")
class DomainEventAutoConfigurationTest {

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withConfiguration(
              AutoConfigurations.of(
                  ObservabilityAutoConfiguration.class,
                  DomainEventAutoConfiguration.class))
          .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
          .withBean(NamedParameterJdbcTemplate.class, () -> mock(NamedParameterJdbcTemplate.class))
          .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
          .withBean(ObjectMapper.class, ObjectMapper::new);

  @Test
  @DisplayName("具备 JdbcClient 且无 RocketMQTemplate 时，应装配默认进程内 Outbox 完整组件")
  void shouldAutoConfigureInProcessOutboxWhenJdbcClientPresent() {
    contextRunner.run(
        context -> {
          assertThat(context).hasSingleBean(DomainEventTypeResolver.class);
          assertThat(context).hasSingleBean(OutboxRepository.class);
          assertThat(context).hasSingleBean(OutboxRelayScheduler.class);
          assertThat(context).hasSingleBean(DomainEventPublisher.class);
          assertThat(context).hasSingleBean(EventTransport.class);
          assertThat(context.getBean(EventTransport.class))
              .isInstanceOf(InProcessOrderedEventTransport.class);
          assertThat(context).doesNotHaveBean(RocketMqEventConsumerSupport.class);
        });
  }

  @Test
  @DisplayName("存在 RocketMQTemplate 且启用 RocketMQ 时，应自动装配 RocketMQ 组合通道与消费端支持组件")
  void shouldAutoConfigureRocketMqTransportWhenRocketMqTemplatePresent() {
    contextRunner
        .withBean(RocketMQTemplate.class, () -> mock(RocketMQTemplate.class))
        .run(
            context -> {
              assertThat(context).hasSingleBean(EventTransport.class);
              assertThat(context.getBean(EventTransport.class))
                  .isInstanceOf(RocketMqOrderedEventTransport.class);
              assertThat(context).hasSingleBean(RocketMqEventConsumerSupport.class);
            });
  }

  @Test
  @DisplayName("配置 alpha.domain-event.enabled=false 时应关闭自动装配")
  void shouldBackOffWhenDisabled() {
    contextRunner
        .withPropertyValues("alpha.domain-event.enabled=false")
        .run(
            context -> {
              assertThat(context).doesNotHaveBean(DomainEventPublisher.class);
              assertThat(context).doesNotHaveBean(OutboxRelayScheduler.class);
            });
  }

  @Test
  @DisplayName("无数据源（缺少 JdbcClient）时应安全退让不报错")
  void shouldBackOffWhenNoJdbcClient() {
    new ApplicationContextRunner()
        .withConfiguration(
            AutoConfigurations.of(
                JacksonAutoConfiguration.class,
                ObservabilityAutoConfiguration.class,
                DomainEventAutoConfiguration.class))
        .run(context -> assertThat(context).doesNotHaveBean(DomainEventPublisher.class));
  }

  @Test
  @DisplayName("业务服务自定义 EventTransport 时，默认通道应自动退让")
  void shouldUseCustomEventTransportWhenProvided() {
    EventTransport customTransport = mock(EventTransport.class);
    contextRunner
        .withBean(EventTransport.class, () -> customTransport)
        .run(
            context -> {
              assertThat(context).hasSingleBean(EventTransport.class);
              assertThat(context.getBean(EventTransport.class)).isSameAs(customTransport);
            });
  }
}
