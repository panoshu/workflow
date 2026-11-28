package com.alpha.core.event.starter.transport;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.event.api.IntegrationEvent;
import com.alpha.core.event.starter.outbox.OutboxEventRecord;
import com.alpha.core.observability.api.BusinessIdValidator;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.util.StringUtils;

import java.util.Map;

/**
 * 组合事件投递器：
 * 1. 先执行进程内有序消费（InProcessOrderedEventTransport）。
 * 2. 若事件属于跨服务集成事件（实现 IntegrationEvent 或配置了 topicMappings），
 * 再通过 RocketMQ {@code syncSendOrderly} 按 businessId 严格顺序发送到 Broker。
 */
public class RocketMqOrderedEventTransport implements EventTransport {

  public static final String HEADER_EVENT_ID = "X-Event-Id";
  public static final String HEADER_EVENT_TYPE = "X-Event-Type";
  public static final String HEADER_TRACE_PARENT = "traceparent";
  public static final String HEADER_BAGGAGE = "baggage";
  private static final Logger log = LoggerFactory.getLogger(RocketMqOrderedEventTransport.class);
  private final InProcessOrderedEventTransport inProcessTransport;
  private final RocketMQTemplate rocketMQTemplate;
  private final Map<String, String> topicMappings;
  private final long sendTimeoutMs;

  public RocketMqOrderedEventTransport(
      InProcessOrderedEventTransport inProcessTransport,
      RocketMQTemplate rocketMQTemplate,
      Map<String, String> topicMappings,
      long sendTimeoutMs) {
    this.inProcessTransport = inProcessTransport;
    this.rocketMQTemplate = rocketMQTemplate;
    this.topicMappings = topicMappings != null ? Map.copyOf(topicMappings) : Map.of();
    this.sendTimeoutMs = sendTimeoutMs;
  }

  @Override
  public void send(OutboxEventRecord rawRecord, DomainEvent deserializedEvent) throws Exception {
    // 1. 先执行本服务进程内顺序消费（带消费幂等锁）
    inProcessTransport.send(rawRecord, deserializedEvent);

    // 2. 解析目标 Topic（未配置 Topic 的纯内部事件到此结束）
    String destination = resolveDestination(rawRecord, deserializedEvent);
    if (!StringUtils.hasText(destination)) {
      return;
    }

    // 3. 构造携带全链路 Trace 与 BusinessId 的消息报文
    MessageBuilder<String> builder =
        MessageBuilder.withPayload(rawRecord.payload())
            .setHeader(HEADER_EVENT_ID, rawRecord.eventId())
            .setHeader(HEADER_EVENT_TYPE, rawRecord.eventType());

    if (!OutboxEventRecord.DEFAULT_BUSINESS_ID.equals(rawRecord.businessId())) {
      builder
          .setHeader(BusinessIdValidator.HEADER_NAME, rawRecord.businessId())
          .setHeader(
              HEADER_BAGGAGE, BusinessIdValidator.BAGGAGE_KEY + "=" + rawRecord.businessId());
    }
    if (StringUtils.hasText(rawRecord.traceParent())) {
      builder.setHeader(HEADER_TRACE_PARENT, rawRecord.traceParent());
    }

    Message<String> message = builder.build();

    // 4. 按 businessId 作为分区路由键同步发送顺序消息（失败抛异常触发 Outbox 队头阻塞重试）
    SendResult sendResult =
        rocketMQTemplate.syncSendOrderly(
            destination, message, rawRecord.businessId(), sendTimeoutMs);

    if (sendResult == null || sendResult.getSendStatus() != SendStatus.SEND_OK) {
      throw new IllegalStateException(
          "RocketMQ 顺序消息发送未成功: destination="
              + destination
              + ", status="
              + (sendResult != null ? sendResult.getSendStatus() : "null"));
    }

    log.debug(
        "RocketMQ 顺序消息投递成功: destination={}, bizId={}, eventId={}, msgId={}",
        destination,
        rawRecord.businessId(),
        rawRecord.eventId(),
        sendResult.getMsgId());
  }

  private String resolveDestination(OutboxEventRecord rawRecord, DomainEvent event) {
    // 优先使用配置文件映射（支持运维动态覆盖 Topic）
    String mapped = topicMappings.get(rawRecord.eventType());
    if (StringUtils.hasText(mapped)) {
      return mapped;
    }
    if (event instanceof IntegrationEvent integrationEvent
        && StringUtils.hasText(integrationEvent.topic())) {
      String tag = integrationEvent.tag();
      return StringUtils.hasText(tag) && !"*".equals(tag)
          ? integrationEvent.topic() + ":" + tag
          : integrationEvent.topic();
    }
    return null;
  }
}
