package com.alpha.demo.handler;

import com.alpha.core.event.api.DomainEventHandler;
import com.alpha.core.event.starter.transport.RocketMqEventConsumerSupport;
import com.alpha.core.event.starter.transport.RocketMqOrderedEventTransport;
import com.alpha.file.api.event.FileParsedIntegrationEvent;
import com.alpha.file.api.event.FileUploadedIntegrationEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.spring.annotation.ConsumeMode;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnBean(RocketMqEventConsumerSupport.class)
@RocketMQMessageListener(
    topic = "TOPIC_FILE_EVENTS",
    consumerGroup = "demo-app-file-consumer",
    consumeMode = ConsumeMode.ORDERLY
)
@RequiredArgsConstructor
public class RocketMqFileEventConsumer implements RocketMQListener<MessageExt> {

  private final RocketMqEventConsumerSupport consumerSupport;
  private final ObjectMapper objectMapper;
  private final DomainEventHandler<FileUploadedIntegrationEvent> uploadedHandler;
  private final DomainEventHandler<FileParsedIntegrationEvent> parsedHandler;

  @Override
  public void onMessage(MessageExt messageExt) {
    String eventType = messageExt.getUserProperty(RocketMqOrderedEventTransport.HEADER_EVENT_TYPE);
    consumerSupport.consumeIdempotently("demo-app-file-consumer", messageExt, payload -> {
      try {
        if ("file.uploaded.v1".equals(eventType)) {
          uploadedHandler.handle(objectMapper.readValue(payload, FileUploadedIntegrationEvent.class));
        } else if ("file.form.parsed.v1".equals(eventType)) {
          parsedHandler.handle(objectMapper.readValue(payload, FileParsedIntegrationEvent.class));
        } else {
          log.debug("忽略未订阅的事件类型: {}", eventType);
        }
      } catch (Exception ex) {
        throw new IllegalStateException("消费 RocketMQ 文件事件失败: " + eventType, ex);
      }
    });
  }
}
