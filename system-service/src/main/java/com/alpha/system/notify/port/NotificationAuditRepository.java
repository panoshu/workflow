package com.alpha.system.notify.port;

import com.alpha.system.api.SystemDtos;

import java.util.List;

/**
 * 通知投递流水审计仓储端口（与 JDBC 基础设施解耦）。
 */
public interface NotificationAuditRepository {

  void saveLog(
      String notificationId,
      String channel,
      String recipientUserId,
      String recipientAddress,
      String title,
      String status,
      String errorMessage,
      String bizRefId);

  List<SystemDtos.NotificationLogView> findRecent(int limit);
}
