package com.alpha.core.event.starter.transport;

import com.alpha.core.event.starter.outbox.OutboxRepository;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.BusinessIdValidator;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
import org.apache.rocketmq.common.message.MessageExt;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

/**
 * RocketMQ 消费端安全执行模板：
 * 1. 自动从 RocketMQ MessageExt 还原 OpenTelemetry Trace 上下文并开启 Consumer Span。
 * 2. 自动提取 X-Business-Id 并建立 BusinessIdContext 作用域。
 * 3. 在本地数据库事务内抢占消费幂等锁（eventId + consumerName），防止 MQ 重试导致重复消费。
 */
public class RocketMqEventConsumerSupport {

  private static final Logger log = LoggerFactory.getLogger(RocketMqEventConsumerSupport.class);
  private static final String INSTRUMENTATION_NAME = "com.alpha.core.event.consumer";

  private enum RocketMqMessageGetter implements TextMapGetter<MessageExt> {
    INSTANCE;

    @Override
    public Iterable<String> keys(@NonNull MessageExt carrier) {
      return carrier.getProperties() != null
          ? carrier.getProperties().keySet()
          : List.of();
    }

    @Override
    public String get(MessageExt carrier, @NonNull String key) {
      return carrier != null ? carrier.getUserProperty(key) : null;
    }
  }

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

  public void consumeIdempotently(
      String consumerName, MessageExt messageExt, Consumer<String> action) {
    String eventId = messageExt.getUserProperty(RocketMqOrderedEventTransport.HEADER_EVENT_ID);
    if (eventId == null || eventId.isBlank()) {
      eventId = messageExt.getMsgId();
    }

    String eventType = messageExt.getUserProperty(RocketMqOrderedEventTransport.HEADER_EVENT_TYPE);
    String businessId = messageExt.getUserProperty(BusinessIdValidator.HEADER_NAME);
    String payload = new String(messageExt.getBody(), StandardCharsets.UTF_8);

    Context parentContext = extractParentContext(messageExt);
    Tracer tracer = GlobalOpenTelemetry.getTracer(INSTRUMENTATION_NAME);
    Span span =
        tracer
            .spanBuilder("mq.consume " + (StringUtils.hasText(eventType) ? eventType : consumerName))
            .setParent(parentContext)
            .setSpanKind(SpanKind.CONSUMER)
            .setAttribute("messaging.message.id", eventId)
            .setAttribute("alpha.consumer.name", consumerName)
            .startSpan();

    final String finalEventId = eventId;
    try (Scope ignored = span.makeCurrent()) {
      Runnable task =
          () ->
              transactionTemplate.executeWithoutResult(
                  _ -> {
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
        span.setAttribute("alpha.business_id", businessId);
        businessIdContext.runWith(businessId, task);
      } else {
        task.run();
      }
      span.setStatus(StatusCode.OK);
    } catch (Exception ex) {
      span.recordException(ex);
      span.setStatus(StatusCode.ERROR, ex.getMessage());
      throw ex;
    } finally {
      span.end();
    }
  }

  private Context extractParentContext(MessageExt messageExt) {
    if (messageExt == null) {
      return Context.current();
    }
    return GlobalOpenTelemetry.getPropagators()
        .getTextMapPropagator()
        .extract(Context.root(), messageExt, RocketMqMessageGetter.INSTANCE);
  }
}
