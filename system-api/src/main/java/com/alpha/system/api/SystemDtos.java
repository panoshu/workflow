package com.alpha.system.api;

import java.time.Instant;
import java.util.List;

/**
 * 平台公共支撑服务 API DTO。
 */
public final class SystemDtos {
  private SystemDtos() {}

  public record ConfigItemReq(String key, String value, String description) {}

  public record ConfigItemView(String key, String value, String description, Instant updatedAt) {}

  public record DictItemReq(String dictType, String itemCode, String itemLabel, int sortOrder, boolean enabled) {}

  public record SiteMessageView(
      String messageId,
      String recipientUserId,
      String channel,
      String category,
      String title,
      String content,
      String bizRefId,
      boolean read,
      Instant createdAt,
      Instant readAt
  ) {}

  public record MessageInboxResponse(long unreadCount, List<SiteMessageView> items) {}

  public record SendMessageRequest(
      String recipientUserId,
      String channel,
      String category,
      String title,
      String content,
      String bizRefId
  ) {}

  public record NoticeView(
      String noticeId,
      String title,
      String content,
      String targetChannel,
      String targetOperationMode,
      String targetPlanCode,
      boolean forceAck,
      Instant createdAt
  ) {}

  public record PublishNoticeRequest(
      String title,
      String content,
      String targetChannel,
      String targetOperationMode,
      String targetPlanCode,
      boolean forceAck
  ) {}
}
