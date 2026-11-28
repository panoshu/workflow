package com.alpha.core.event.starter.transport;

import com.alpha.core.event.starter.outbox.OutboxRepository;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.BusinessIdValidator;
import org.apache.rocketmq.common.message.MessageExt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * RocketMQ 消费端安全执行模板：
 * 1. 自动从 RocketMQ MessageExt 提取 X-Business-Id 并建立 BusinessIdContext 作用域。
 * 2. 在本地数据库事务内抢占消费幂等锁（eventId + consumerName），防止 MQ 重试导致重复消费。
 */
public class RocketMqEventConsumerSupport {

  private static final Logger log = LoggerFactory.getLogger(RocketMqEventConsumerSupport.class);

  private final BusinessIdContext businessIdContext;
  private final OutboxRepository outboxRepository;
  private final TransactionTemplate transactionTemplate;

  public RocketMqEventConsumerSupport(
      BusinessIdContext businessIdContext,
      OutboxRepository outboxRepository,
      TransactionTemplate transactionTemplate) {
    this.businessIdContext = businessIdContext;
    this.outboxRepository = outboxRepository;
    this.transactionTemplate = transactionTemplate;
  }

  /**
   * 在恢复业务上下文与幂等保护下安全消费 RocketMQ 消息。
   *
   * @param consumerName 消费者唯一标识（用于幂等去重）
   * @param messageExt   RocketMQ 原始消息
   * @param action       实际业务处理回调（接收 UTF-8 JSON 字符串）
   */
  public void consumeIdempotently(
      String consumerName, MessageExt messageExt, Consumer<String> action) {
    String eventId = messageExt.getUserProperty(RocketMqOrderedEventTransport.HEADER_EVENT_ID);
    if (eventId == null || eventId.isBlank()) {
      eventId = messageExt.getMsgId();
    }

    String businessId = messageExt.getUserProperty(BusinessIdValidator.HEADER_NAME);
    String payload = new String(messageExt.getBody(), StandardCharsets.UTF_8);

    final String finalEventId = eventId;
    Runnable task =
        () ->
            transactionTemplate.executeWithoutResult(
                status -> {
                  String bizForLock =
                      BusinessIdValidator.isValid(businessId) ? businessId : "DEFAULT";
                  boolean acquired =
                      outboxRepository.tryAcquireConsumeLock(
                          finalEventId, consumerName, bizForLock);
                  if (!acquired) {
                    log.info(
                        "RocketMQ 消息已消费过，自动幂等跳过: eventId={}, consumer={}",
                        finalEventId,
                        consumerName);
                    return;
                  }
                  action.accept(payload);
                });

    if (BusinessIdValidator.isValid(businessId)) {
      businessIdContext.runWith(businessId, task);
    } else {
      task.run();
    }
  }
}
