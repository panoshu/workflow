package com.alpha.system.notify.spi;

import com.alpha.system.api.SystemDtos;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.Optional;

/**
 * 领域事件 -> 多渠道通知翻译器（开闭原则：新增业务事件通知只需新增实现 Bean）。
 */
public interface NotificationEventTranslator {

  boolean supports(String eventType);

  Optional<SystemDtos.SendNotificationRequest> translate(String eventType, JsonNode payload);
}
