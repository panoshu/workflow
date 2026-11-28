package com.alpha.core.event.starter.outbox;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * 基于 Spring JdbcClient 的发件箱与消费幂等仓储（无需引入 MyBatis/JPA 即可工作）。
 */
public class OutboxRepository {

  private final JdbcClient jdbcClient;

  public OutboxRepository(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  /**
   * 在当前业务事务内写入单条发件箱记录。
   */
  public void insert(OutboxEventRecord record) {
    jdbcClient
        .sql(
            """
                INSERT INTO domain_event_outbox
                  (event_id, business_id, event_type, payload, occurred_at, trace_parent, status, retry_count, next_retry_at)
                VALUES
                  (:eventId, :businessId, :eventType, :payload, :occurredAt, :traceParent, :status, 0, :nextRetryAt)
                """)
        .param("eventId", record.eventId())
        .param("businessId", record.businessId())
        .param("eventType", record.eventType())
        .param("payload", record.payload())
        .param("occurredAt", Timestamp.from(record.occurredAt()))
        .param("traceParent", record.traceParent())
        .param("status", OutboxEventRecord.STATUS_PENDING)
        .param("nextRetryAt", Timestamp.from(record.nextRetryAt()))
        .update();
  }

  /**
   * 按自增主键 id 严格升序捞取到期的待投递事件（保证全局与同 businessId 绝对有序）。
   */
  public List<OutboxEventRecord> findPendingBatch(Instant now, int limit) {
    return jdbcClient
        .sql(
            """
                SELECT id, event_id, business_id, event_type, payload, occurred_at,
                       trace_parent, status, retry_count, next_retry_at, last_error
                FROM domain_event_outbox
                WHERE status = 'PENDING' AND next_retry_at <= :now
                ORDER BY id ASC
                LIMIT :limit
                """)
        .param("now", Timestamp.from(now))
        .param("limit", limit)
        .query(
            (rs, rowNum) ->
                new OutboxEventRecord(
                    rs.getLong("id"),
                    rs.getString("event_id"),
                    rs.getString("business_id"),
                    rs.getString("event_type"),
                    rs.getString("payload"),
                    rs.getTimestamp("occurred_at").toInstant(),
                    rs.getString("trace_parent"),
                    rs.getString("status"),
                    rs.getInt("retry_count"),
                    rs.getTimestamp("next_retry_at").toInstant(),
                    rs.getString("last_error")))
        .list();
  }

  /**
   * 乐观锁标记发送成功（防止多实例并发重复更新）。
   */
  public boolean markSent(long id) {
    int updated =
        jdbcClient
            .sql(
                """
                    UPDATE domain_event_outbox
                    SET status = 'SENT', updated_at = CURRENT_TIMESTAMP(6)
                    WHERE id = :id AND status = 'PENDING'
                    """)
            .param("id", id)
            .update();
    return updated > 0;
  }

  /**
   * 记录投递失败并计算指数退避重试时间；超过最大重试次数则标记为 DEAD 死信人工介入。
   */
  public void markFailed(long id, int nextRetryCount, Instant nextRetryAt, boolean dead, String error) {
    String truncatedError = error != null && error.length() > 500 ? error.substring(0, 500) : error;
    jdbcClient
        .sql(
            """
                UPDATE domain_event_outbox
                SET status = :status,
                    retry_count = :retryCount,
                    next_retry_at = :nextRetryAt,
                    last_error = :lastError,
                    updated_at = CURRENT_TIMESTAMP(6)
                WHERE id = :id AND status = 'PENDING'
                """)
        .param("status", dead ? OutboxEventRecord.STATUS_DEAD : OutboxEventRecord.STATUS_PENDING)
        .param("retryCount", nextRetryCount)
        .param("nextRetryAt", Timestamp.from(nextRetryAt))
        .param("lastError", truncatedError)
        .param("id", id)
        .update();
  }

  /**
   * 消费幂等检查并占位：利用数据库唯一约束保证同一消费者对同一事件只成功执行一次。
   *
   * @return true 表示首次消费允许执行；false 表示已消费过应跳过
   */
  public boolean tryAcquireConsumeLock(String eventId, String consumerName, String businessId) {
    try {
      jdbcClient
          .sql(
              """
                  INSERT INTO domain_event_consumed (event_id, consumer_name, business_id)
                  VALUES (:eventId, :consumerName, :businessId)
                  """)
          .param("eventId", eventId)
          .param("consumerName", consumerName)
          .param("businessId", businessId)
          .update();
      return true;
    } catch (DuplicateKeyException ex) {
      return false;
    }
  }
}
