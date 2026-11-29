package com.alpha.core.event.starter.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Map;

@ConfigurationProperties(prefix = "alpha.domain-event")
public record DomainEventProperties(
    @DefaultValue("true") boolean enabled,
    @DefaultValue OutboxProperties outbox,
    @DefaultValue RocketMqProperties rocketmq) {

  public record OutboxProperties(
      @DefaultValue("2000") long pollIntervalMs,
      @DefaultValue("100") int batchSize,
      @DefaultValue("6") int maxRetries,
      @DefaultValue("1000") long baseBackoffMs,
      @DefaultValue("4") int relayThreads,
      @DefaultValue("30000") long lockLeaseMs,
      @DefaultValue("7") int retentionDays,
      @DefaultValue("0 0 3 * * ?") String cleanupCron,
      @DefaultValue("true") boolean virtualThreads) {
  }

  public record RocketMqProperties(
      @DefaultValue("true") boolean enabled,
      @DefaultValue("3000") long sendTimeoutMs,
      @DefaultValue Map<String, String> topicMappings) {
  }
}
