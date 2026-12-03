package com.alpha.system.api;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * 平台公共支撑服务 API DTO。
 */
public final class SystemDtos {
  private SystemDtos() {
  }

  public record ConfigItemReq(String key, String value, String description) {
  }

  public record ConfigItemView(String key, String value, String description, Instant updatedAt) {
  }

  public record DictItemReq(String dictType, String itemCode, String itemLabel, int sortOrder, boolean enabled) {
  }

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
  ) {
  }

  public record MessageInboxResponse(long unreadCount, List<SiteMessageView> items) {
  }

  public record SendMessageRequest(
      String recipientUserId,
      String channel,
      String category,
      String title,
      String content,
      String bizRefId
  ) {
  }

  /**
   * 统一多渠道通知发送请求
   */
  public record SendNotificationRequest(
      String recipientUserId,
      String recipientAddress,
      String portalChannel,
      Set<NotificationChannel> channels,
      String category,
      String title,
      String content,
      String bizRefId
  ) {
  }

  public record ChannelDispatchResult(
      String notificationId,
      NotificationChannel channel,
      String status,
      String detail
  ) {
  }

  public record NotificationLogView(
      String notificationId,
      String channel,
      String recipientUserId,
      String recipientAddress,
      String title,
      String status,
      String errorMessage,
      String bizRefId,
      Instant sentAt
  ) {
  }

  /**
   * 发送验证码请求
   */
  public record SendVerifyCodeRequest(
      String scene,
      NotificationChannel channel,
      String target,
      String clientIp,
      String userId
  ) {
  }

  /**
   * 发送验证码响应（不暴露任何内部挡板/渠道回执状态）
   */
  public record SendVerifyCodeResponse(
      String scene,
      String target,
      long ttlSeconds,
      long cooldownSeconds
  ) {
  }

  /**
   * 校验验证码请求
   */
  public record VerifyCodeCheckRequest(
      String scene,
      String target,
      String code,
      boolean consume
  ) {
  }

  /**
   * 校验验证码响应
   */
  public record VerifyCodeCheckResponse(
      boolean passed,
      String reason
  ) {
  }

  public record NoticeView(
      String noticeId,
      String title,
      String content,
      String targetChannel,
      String targetOperationMode,
      String targetPlanCode,
      boolean forceAck,
      Instant createdAt
  ) {
  }

  public record PublishNoticeRequest(
      String title,
      String content,
      String targetChannel,
      String targetOperationMode,
      String targetPlanCode,
      boolean forceAck
  ) {
  }
}
