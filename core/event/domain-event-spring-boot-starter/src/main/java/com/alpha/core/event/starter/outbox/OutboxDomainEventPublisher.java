package com.alpha.core.event.starter.outbox;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.observability.api.BusinessIdContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.context.Context;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.*;

public class OutboxDomainEventPublisher implements DomainEventPublisher {

  /**
   * 事务资源绑定键：防止同一事务内多次调用 publishAll 时重复注册 afterCommit 唤醒钩子
   */
  private static final Object TRIGGER_REGISTERED_KEY = new Object();

  private final OutboxRepository outboxRepository;
  private final ObjectMapper objectMapper;
  private final BusinessIdContext businessIdContext;
  private final OutboxRelayScheduler relayScheduler;

  public OutboxDomainEventPublisher(
      OutboxRepository outboxRepository,
      ObjectMapper objectMapper,
      BusinessIdContext businessIdContext,
      OutboxRelayScheduler relayScheduler) {
    this.outboxRepository = Objects.requireNonNull(outboxRepository, "outboxRepository must not be null");
    this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    this.businessIdContext = Objects.requireNonNull(businessIdContext, "businessIdContext must not be null");
    this.relayScheduler = Objects.requireNonNull(relayScheduler, "relayScheduler must not be null");
  }

  @Override
  public void publishAll(List<? extends DomainEvent> events) {
    Objects.requireNonNull(events, "events must not be null");
    if (events.isEmpty()) {
      return;
    }
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException(
          "DomainEventPublisher.publishAll 必须在数据库事务（@Transactional）内调用，以保障事件不丢失");
    }

    String currentBizId =
        businessIdContext.current().orElse(OutboxEventRecord.DEFAULT_BUSINESS_ID);
    String traceParent = captureTraceParent();
    Instant now = Instant.now();

    for (DomainEvent event : events) {
      Objects.requireNonNull(event, "domainEvent 不能为 null");
      String eventId = UUID.randomUUID().toString().replace("-", "");
      String eventType = event.getClass().getName();
      String payload = serialize(event);

      OutboxEventRecord record =
          new OutboxEventRecord(
              null,
              eventId,
              currentBizId,
              eventType,
              payload,
              event.occurredAt() != null ? event.occurredAt() : now,
              traceParent,
              OutboxEventRecord.STATUS_PENDING,
              0,
              now,
              null);
      outboxRepository.insert(record);
    }

    registerAfterCommitTriggerOnce();
  }

  /**
   * 每个数据库事务最多注册一次 afterCommit 唤醒回调；事务彻底结束（无论提交或回滚）时清理事务资源标记。
   */
  private void registerAfterCommitTriggerOnce() {
    if (TransactionSynchronizationManager.hasResource(TRIGGER_REGISTERED_KEY)) {
      return;
    }
    TransactionSynchronizationManager.bindResource(TRIGGER_REGISTERED_KEY, Boolean.TRUE);
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            relayScheduler.triggerAsync();
          }

          @Override
          public void afterCompletion(int status) {
            if (TransactionSynchronizationManager.hasResource(TRIGGER_REGISTERED_KEY)) {
              TransactionSynchronizationManager.unbindResource(TRIGGER_REGISTERED_KEY);
            }
          }
        });
  }

  private String serialize(DomainEvent event) {
    try {
      return objectMapper.writeValueAsString(event);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("领域事件序列化失败: " + event.getClass().getName(), e);
    }
  }

  private String captureTraceParent() {
    Map<String, String> carrier = new HashMap<>(4);
    GlobalOpenTelemetry.getPropagators()
        .getTextMapPropagator()
        .inject(
            Context.current(),
            carrier,
            (map, key, value) -> {
              if (map != null) {
                map.put(key, value);
              }
            });
    return carrier.get("traceparent");
  }
}
