package com.alpha.system.message;

import com.alpha.system.api.SystemDtos;
import com.alpha.system.message.spi.SiteMessageEventTranslator;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 站内信领域服务：负责站内信收件箱查询、已读标记及领域事件翻译落库。
 */
@Service
public class SiteMessageService {

  private static final Logger log = LoggerFactory.getLogger(SiteMessageService.class);

  private final JdbcClient jdbc;
  private final List<SiteMessageEventTranslator> translators;

  public SiteMessageService(JdbcClient jdbc, List<SiteMessageEventTranslator> translators) {
    this.jdbc = jdbc;
    this.translators = translators;
  }

  public SystemDtos.MessageInboxResponse inbox(String userId, String channel) {
    Long unread = jdbc.sql("""
            SELECT COUNT(*) FROM sys_site_message
            WHERE recipient_user_id = :uid AND (channel = :ch OR channel = 'ALL') AND is_read = FALSE
            """)
        .param("uid", userId)
        .param("ch", channel)
        .query(Long.class)
        .single();

    List<SystemDtos.SiteMessageView> items = jdbc.sql("""
            SELECT message_id, recipient_user_id, channel, category, title, content, biz_ref_id, is_read, created_at, read_at
            FROM sys_site_message
            WHERE recipient_user_id = :uid AND (channel = :ch OR channel = 'ALL')
            ORDER BY created_at DESC
            LIMIT 50
            """)
        .param("uid", userId)
        .param("ch", channel)
        .query((rs, n) -> {
          Timestamp rt = rs.getTimestamp("read_at");
          return new SystemDtos.SiteMessageView(
              rs.getString("message_id"),
              rs.getString("recipient_user_id"),
              rs.getString("channel"),
              rs.getString("category"),
              rs.getString("title"),
              rs.getString("content"),
              rs.getString("biz_ref_id"),
              rs.getBoolean("is_read"),
              rs.getTimestamp("created_at").toInstant(),
              rt != null ? rt.toInstant() : null);
        })
        .list();
    return new SystemDtos.MessageInboxResponse(unread != null ? unread : 0L, items);
  }

  public void markRead(String messageId, String userId) {
    jdbc.sql("""
            UPDATE sys_site_message
            SET is_read = TRUE, read_at = :ts
            WHERE message_id = :mid AND recipient_user_id = :uid
            """)
        .param("ts", Timestamp.from(Instant.now()))
        .param("mid", messageId)
        .param("uid", userId)
        .update();
  }

  public String send(SystemDtos.SendMessageRequest req) {
    String id = "MSG-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    jdbc.sql("""
            INSERT INTO sys_site_message
              (message_id, recipient_user_id, channel, category, title, content, biz_ref_id, is_read)
            VALUES (:id, :uid, :ch, :cat, :t, :c, :ref, FALSE)
            """)
        .param("id", id)
        .param("uid", req.recipientUserId())
        .param("ch", req.channel() != null ? req.channel() : "ALL")
        .param("cat", req.category() != null ? req.category() : "SYSTEM")
        .param("t", req.title())
        .param("c", req.content())
        .param("ref", req.bizRefId())
        .update();
    log.info("站内信发送成功: messageId={}, recipient={}, title={}", id, req.recipientUserId(), req.title());
    return id;
  }

  /**
   * 通过策略链将外部领域事件翻译为站内信
   */
  public void onDomainEvent(String eventType, JsonNode payload) {
    for (SiteMessageEventTranslator translator : translators) {
      if (translator.supports(eventType)) {
        translator.translate(eventType, payload).ifPresent(draft ->
            send(new SystemDtos.SendMessageRequest(
                draft.recipientUserId(), draft.channel(), draft.category(),
                draft.title(), draft.content(), draft.bizRefId())));
      }
    }
  }
}
