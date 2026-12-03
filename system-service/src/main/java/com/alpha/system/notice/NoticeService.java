package com.alpha.system.notice;

import com.alpha.system.api.SystemDtos;
import com.alpha.system.notice.spi.NoticeTargetMatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * 业务公告发布与强制确认服务（不耦合在登录链路中，由 BFF 在工作台聚合展示与阻断）。
 */
@Service
public class NoticeService {

  private static final Logger log = LoggerFactory.getLogger(NoticeService.class);

  private final JdbcClient jdbc;
  private final List<NoticeTargetMatcher> matchers;

  public NoticeService(JdbcClient jdbc, List<NoticeTargetMatcher> matchers) {
    this.jdbc = jdbc;
    this.matchers = matchers;
  }

  private static String nonBlank(String v, String fallback) {
    return (v == null || v.isBlank()) ? fallback : v;
  }

  public List<SystemDtos.NoticeView> pendingNotices(
      String userId, String channel, String operationMode, String planCode) {
    List<SystemDtos.NoticeView> candidates = jdbc.sql("""
            SELECT n.notice_id, n.title, n.content, n.target_channel, n.target_operation_mode,
                   n.target_plan_code, n.force_ack, n.created_at
            FROM sys_notice n
            WHERE n.enabled = TRUE
              AND NOT EXISTS (
                SELECT 1 FROM sys_notice_ack a
                WHERE a.notice_id = n.notice_id AND a.user_id = :uid
              )
            ORDER BY n.created_at DESC
            """)
        .param("uid", userId)
        .query((rs, row) -> new SystemDtos.NoticeView(
            rs.getString("notice_id"),
            rs.getString("title"),
            rs.getString("content"),
            rs.getString("target_channel"),
            rs.getString("target_operation_mode"),
            rs.getString("target_plan_code"),
            rs.getBoolean("force_ack"),
            rs.getTimestamp("created_at").toInstant()))
        .list();

    NoticeTargetMatcher.NoticeContext ctx =
        new NoticeTargetMatcher.NoticeContext(userId, channel, operationMode, planCode);
    return candidates.stream()
        .filter(n -> matchers.stream().allMatch(m -> m.matches(n, ctx)))
        .toList();
  }

  public void acknowledge(String noticeId, String userId) {
    jdbc.sql("""
            INSERT IGNORE INTO sys_notice_ack (notice_id, user_id)
            VALUES (:nid, :uid)
            """)
        .param("nid", noticeId)
        .param("uid", userId)
        .update();
    log.info("用户确认公告知晓: noticeId={}, userId={}", noticeId, userId);
  }

  public String publish(SystemDtos.PublishNoticeRequest req, String operatorId) {
    String id = "NTC-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    jdbc.sql("""
            INSERT INTO sys_notice
              (notice_id, title, content, target_channel, target_operation_mode, target_plan_code, force_ack, enabled, created_by)
            VALUES (:id, :t, :c, :ch, :om, :pc, :fa, TRUE, :op)
            """)
        .param("id", id)
        .param("t", req.title())
        .param("c", req.content())
        .param("ch", nonBlank(req.targetChannel(), "ALL"))
        .param("om", nonBlank(req.targetOperationMode(), "ALL"))
        .param("pc", nonBlank(req.targetPlanCode(), "ALL"))
        .param("fa", req.forceAck())
        .param("op", operatorId)
        .update();
    log.info("发布业务公告: noticeId={}, channel={}, forceAck={}, operator={}",
        id, req.targetChannel(), req.forceAck(), operatorId);
    return id;
  }
}
