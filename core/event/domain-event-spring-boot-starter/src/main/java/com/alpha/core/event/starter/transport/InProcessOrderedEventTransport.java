package com.alpha.core.event.starter.transport;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.event.api.DomainEventHandler;
import com.alpha.core.event.starter.outbox.OutboxEventRecord;
import com.alpha.core.event.starter.outbox.OutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * 默认投递器：在当前线程内按顺序逐个调用匹配的 {@link DomainEventHandler}，
 * 每个处理器均受 {@code domain_event_consumed} 幂等表保护。
 */
public class InProcessOrderedEventTransport implements EventTransport {

  private static final Logger log = LoggerFactory.getLogger(InProcessOrderedEventTransport.class);

  private final List<DomainEventHandler<?>> handlers;
  private final OutboxRepository outboxRepository;
  private final TransactionTemplate transactionTemplate;

  public InProcessOrderedEventTransport(
      List<DomainEventHandler<?>> handlers,
      OutboxRepository outboxRepository,
      TransactionTemplate transactionTemplate) {
    this.handlers = handlers != null ? List.copyOf(handlers) : List.of();
    this.outboxRepository = outboxRepository;
    this.transactionTemplate = transactionTemplate;
  }

  @Override
  @SuppressWarnings({"unchecked", "rawtypes"})
  public void send(OutboxEventRecord rawRecord, DomainEvent deserializedEvent) {
    for (DomainEventHandler handler : handlers) {
      if (!handler.supportedEventType().isInstance(deserializedEvent)) {
        continue;
      }

      // 幂等占位 + 消费业务在同一本地事务内完成：若消费抛异常，去重记录自动回滚，确保下次按序重发能重新执行
      transactionTemplate.executeWithoutResult(
          status -> {
            boolean acquired =
                outboxRepository.tryAcquireConsumeLock(
                    rawRecord.eventId(), handler.consumerName(), rawRecord.businessId());
            if (!acquired) {
              log.debug(
                  "领域事件已消费过，自动幂等跳过: eventId={}, consumer={}",
                  rawRecord.eventId(),
                  handler.consumerName());
              return;
            }
            handler.handle(deserializedEvent);
          });
    }
  }
}
