package com.alpha.core.event.starter.autoconfigure;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.event.starter.outbox.OutboxRelayScheduler;
import com.alpha.core.event.starter.outbox.OutboxRepository;
import com.alpha.core.event.starter.transport.EventTransport;
import com.alpha.core.observability.starter.autoconfigure.ObservabilityAutoConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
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
          // 直接提供核心依赖的 Mock Bean，无需拉起 DataSource / Jdbc / Jackson / Transaction 整套配置
          .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
          .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
          .withBean(ObjectMapper.class, ObjectMapper::new);

  @Test
  @DisplayName("具备 JdbcClient 时应自动装配完整 Outbox 与 Relay 组件")
  void shouldAutoConfigureWhenJdbcClientPresent() {
    contextRunner.run(
        context -> {
          assertThat(context).hasSingleBean(OutboxRepository.class);
          assertThat(context).hasSingleBean(EventTransport.class);
          assertThat(context).hasSingleBean(OutboxRelayScheduler.class);
          assertThat(context).hasSingleBean(DomainEventPublisher.class);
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
  @DisplayName("业务服务自定义 EventTransport（如 RocketMQ 顺序投递适配器）时，默认通道应自动退让")
  void shouldUseCustomInProcessOrderedEventTransportWhenProvided() {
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
