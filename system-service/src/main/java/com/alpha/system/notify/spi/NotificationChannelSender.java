package com.alpha.system.notify.spi;

import com.alpha.system.api.NotificationChannel;

/**
 * 通知渠道发送策略接口（开闭原则：新增通知渠道只需新增实现 Bean，分发主流程无需改动）。
 */
public interface NotificationChannelSender {

  NotificationChannel channel();

  /**
   * 返回投递回执说明
   */
  String send(NotificationMessage message);

  record NotificationMessage(
      String notificationId,
      String recipientUserId,
      String recipientAddress,
      String portalChannel,
      String category,
      String title,
      String content,
      String bizRefId
  ) {
  }
}
