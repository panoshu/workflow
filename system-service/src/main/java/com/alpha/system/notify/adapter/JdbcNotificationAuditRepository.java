package com.alpha.system.notify.adapter;

import com.alpha.system.api.SystemDtos;
import com.alpha.system.notify.port.NotificationAuditRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class JdbcNotificationAuditRepository implements NotificationAuditRepository {

  private final JdbcClient jdbc;

  public JdbcNotificationAuditRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void saveLog(
      String notificationId,
      String channel,
      String recipientUserId,
      String recipientAddress,
      String title,
      String status,
      String errorMessage,
      String bizRefId) {
    jdbc.sql("""
            INSERT INTO sys_notification_log
              (notification_id, channel, recipient_user_id, recipient_address, title, status, error_message, biz_ref_id)
            VALUES (:nid, :ch, :uid, :addr, :t, :st, :err, :ref)
            """)
        .param("nid", notificationId)
        .param("ch", channel)
        .param("uid", recipientUserId)
        .param("addr", recipientAddress)
        .param("t", title)
        .param("st", status)
        .param("err", errorMessage)
        .param("ref", bizRefId)
        .update();
  }

  @Override
  public List<SystemDtos.NotificationLogView> findRecent(int limit) {
    return jdbc.sql("""
            SELECT notification_id, channel, recipient_user_id, recipient_address,
                   title, status, error_message, biz_ref_id, sent_at
            FROM sys_notification_log
            ORDER BY id DESC
            LIMIT :lim
            """)
        .param("lim", limit)
        .query((rs, n) -> new SystemDtos.NotificationLogView(
            rs.getString("notification_id"),
            rs.getString("channel"),
            rs.getString("recipient_user_id"),
            rs.getString("recipient_address"),
            rs.getString("title"),
            rs.getString("status"),
            rs.getString("error_message"),
            rs.getString("biz_ref_id"),
            rs.getTimestamp("sent_at").toInstant()))
        .list();
  }
}
