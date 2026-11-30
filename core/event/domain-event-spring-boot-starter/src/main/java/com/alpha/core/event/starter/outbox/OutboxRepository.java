package com.alpha.core.event.starter.outbox;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 基于 Spring JdbcClient 的发件箱与消费幂等仓储。
 * 支持多实例分布式租约抢占（FOR UPDATE SKIP LOCKED）与防队头饥饿查询。
 */
public class OutboxRepository {

  private final JdbcClient jdbcClient;
  private final NamedParameterJdbcTemplate namedJdbcTemplate;
  private final TransactionTemplate transactionTemplate;

  public OutboxRepository(
      JdbcClient jdbcClient,
      NamedParameterJdbcTemplate namedJdbcTemplate,
      TransactionTemplate transactionTemplate) {
    this.jdbcClient = jdbcClient;
    this.namedJdbcTemplate = namedJdbcTemplate;
    this.transactionTemplate = transactionTemplate;
  }

  public void insert(OutboxEventRecord record) {
    insertAll(List.of(record));
  }

  /**
   * 批量写入发件箱记录（保持列表元素顺序，保证自增主键 id 严格递增）。
   */
  public void insertAll(List<OutboxEventRecord> records) {
    if (records == null || records.isEmpty()) {
      return;
    }
    String sql =
        """
            INSERT INTO domain_event_outbox
              (event_id, business_id, event_type, payload, occurred_at, trace_parent, status, retry_count, next_retry_at)
            VALUES
              (:eventId, :businessId, :eventType, :payload, :occurredAt, :traceParent, :status, 0, :nextRetryAt)
            """;

    MapSqlParameterSource[] batchParams =
        records.stream()
            .map(
                record ->
                    new MapSqlParameterSource()
                        .addValue("eventId", record.eventId())
                        .addValue("businessId", record.businessId())
                        .addValue("eventType", record.eventType())
                        .addValue("payload", record.payload())
                        .addValue("occurredAt", Timestamp.from(record.occurredAt()))
                        .addValue("traceParent", record.traceParent())
                        .addValue("status", OutboxEventRecord.STATUS_PENDING)
                        .addValue("nextRetryAt", Timestamp.from(record.nextRetryAt())))
            .toArray(MapSqlParameterSource[]::new);

    namedJdbcTemplate.batchUpdate(sql, batchParams);
  }

  /**
   * 原子抢占一批待投递事件（多实例安全 + 防队头饥饿）：
   * 1. 通过 NOT EXISTS 跳过当前存在“未到期重试记录”的 businessId，防止单个异常业务阻塞整个队列。
   * 2. 跳过已被其他活跃实例租约锁定的记录（locked_until > now）。
   * 3. 使用 FOR UPDATE SKIP LOCKED 避免多实例扫描同一批记录产生行锁等待与重复投递。
   * 4. 锁定后立即写入当前实例的 locked_by 与 locked_until 租约，并释放数据库行锁。
   */
  public List<OutboxEventRecord> claimPendingBatch(
      String instanceId, Instant now, Duration leaseDuration, int limit) {
    return transactionTemplate.execute(
        status -> {
          Timestamp nowTs = Timestamp.from(now);
          List<OutboxEventRecord> candidates =
              jdbcClient
                  .sql(
                      """
                          SELECT o.id, o.event_id, o.business_id, o.event_type, o.payload, o.occurred_at,
                                 o.trace_parent, o.status, o.retry_count, o.next_retry_at, o.last_error,
                                 o.locked_by, o.locked_until
                          FROM domain_event_outbox o
                          WHERE o.status = 'PENDING'
                            AND o.next_retry_at <= :now
                            AND (o.locked_until IS NULL OR o.locked_until <= :now)
                            AND NOT EXISTS (
                              SELECT 1
                              FROM domain_event_outbox blocked
                              WHERE blocked.business_id = o.business_id
                                AND blocked.status = 'PENDING'
                                AND (blocked.next_retry_at > :now OR blocked.locked_until > :now)
                                AND blocked.id < o.id
                            )
                          ORDER BY o.id ASC
                          LIMIT :limit
                          FOR UPDATE SKIP LOCKED
                          """)
                  .param("now", nowTs)
                  .param("limit", limit)
                  .query(
                      (rs, rowNum) -> {
                        Timestamp lockedUntilTs = rs.getTimestamp("locked_until");
                        return new OutboxEventRecord(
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
                            rs.getString("last_error"),
                            rs.getString("locked_by"),
                            lockedUntilTs != null ? lockedUntilTs.toInstant() : null);
                      })
                  .list();

          if (candidates.isEmpty()) {
            return List.of();
          }

          Instant leaseUntil = now.plus(leaseDuration);
          List<Long> ids = candidates.stream().map(OutboxEventRecord::id).toList();
          String inClause =
              ids.stream().map(String::valueOf).collect(Collectors.joining(","));

          jdbcClient
              .sql(
                  "UPDATE domain_event_outbox "
                      + "SET locked_by = :instanceId, locked_until = :leaseUntil, updated_at = CURRENT_TIMESTAMP(6) "
                      + "WHERE id IN ("
                      + inClause
                      + ") AND status = 'PENDING'")
              .param("instanceId", instanceId)
              .param("leaseUntil", Timestamp.from(leaseUntil))
              .update();

          return candidates.stream()
              .map(
                  r ->
                      new OutboxEventRecord(
                          r.id(),
                          r.eventId(),
                          r.businessId(),
                          r.eventType(),
                          r.payload(),
                          r.occurredAt(),
                          r.traceParent(),
                          r.status(),
                          r.retryCount(),
                          r.nextRetryAt(),
                          r.lastError(),
                          instanceId,
                          leaseUntil))
              .toList();
        });
  }

  /**
   * 乐观锁标记发送成功并清空租约信息。
   */
  public boolean markSent(long id, String instanceId) {
    int updated =
        jdbcClient
            .sql(
                """
                    UPDATE domain_event_outbox
                    SET status = 'SENT',
                        locked_by = NULL,
                        locked_until = NULL,
                        updated_at = CURRENT_TIMESTAMP(6)
                    WHERE id = :id
                      AND status = 'PENDING'
                      AND (locked_by = :instanceId OR locked_by IS NULL)
                    """)
            .param("id", id)
            .param("instanceId", instanceId)
            .update();
    return updated > 0;
  }

  /**
   * 记录投递失败、计算指数退避时间并释放租约锁；超过最大重试次数则标记为 DEAD 死信。
   */
  public void markFailed(
      long id,
      String instanceId,
      int nextRetryCount,
      Instant nextRetryAt,
      boolean dead,
      String error) {
    String truncatedError = error != null && error.length() > 500 ? error.substring(0, 500) : error;
    jdbcClient
        .sql(
            """
                UPDATE domain_event_outbox
                SET status = :status,
                    retry_count = :retryCount,
                    next_retry_at = :nextRetryAt,
                    last_error = :lastError,
                    locked_by = NULL,
                    locked_until = NULL,
                    updated_at = CURRENT_TIMESTAMP(6)
                WHERE id = :id
                  AND status = 'PENDING'
                  AND (locked_by = :instanceId OR locked_by IS NULL)
                """)
        .param("status", dead ? OutboxEventRecord.STATUS_DEAD : OutboxEventRecord.STATUS_PENDING)
        .param("retryCount", nextRetryCount)
        .param("nextRetryAt", Timestamp.from(nextRetryAt))
        .param("lastError", truncatedError)
        .param("id", id)
        .param("instanceId", instanceId)
        .update();
  }

  /**
   * 释放同一 businessId 下因队头阻塞未执行的后续记录租约，使其在队头恢复后可被立即调度。
   */
  public void releaseLeases(List<Long> ids, String instanceId) {
    if (ids == null || ids.isEmpty()) {
      return;
    }
    String inClause = ids.stream().map(String::valueOf).collect(Collectors.joining(","));
    jdbcClient
        .sql(
            "UPDATE domain_event_outbox "
                + "SET locked_by = NULL, locked_until = NULL "
                + "WHERE id IN ("
                + inClause
                + ") AND status = 'PENDING' AND locked_by = :instanceId")
        .param("instanceId", instanceId)
        .update();
  }

  /**
   * 消费幂等检查并占位：利用数据库唯一约束保证同一消费者对同一事件只成功执行一次。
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

  /**
   * 清理指定时间之前的已投递历史数据，防止单表无限膨胀。
   */
  public int deleteSentBefore(Instant threshold, int batchLimit) {
    return jdbcClient
        .sql(
            """
                DELETE FROM domain_event_outbox
                WHERE status = 'SENT' AND updated_at < :threshold
                LIMIT :limit
                """)
        .param("threshold", Timestamp.from(threshold))
        .param("limit", batchLimit)
        .update();
  }
}
