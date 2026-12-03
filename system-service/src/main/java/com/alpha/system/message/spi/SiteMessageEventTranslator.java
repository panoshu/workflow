package com.alpha.system.message.spi;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Optional;

/**
 * 领域事件 -> 站内信翻译策略接口（开闭原则：新增站内信通知场景只需新增 Translator Bean）。
 */
public interface SiteMessageEventTranslator {

  /**
   * 是否支持翻译该事件类型
   */
  boolean supports(String eventType);

  /**
   * 将事件载荷翻译为站内信草稿；无需发送时返回 Optional.empty()
   */
  Optional<SiteMessageDraft> translate(String eventType, JsonNode payload);

  record SiteMessageDraft(
      String recipientUserId,
      String channel,
      String category,
      String title,
      String content,
      String bizRefId
  ) {
  }
}
