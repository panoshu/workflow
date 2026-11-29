package com.alpha.core.event.starter.outbox;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("OutboxRepository 数据库持久化、多实例租约抢占与防饥饿测试")
class OutboxRepositoryTest {

  private static final String INSTANCE_A = "node-A";
  private static final String INSTANCE_B = "node-B";
  private static final Duration LEASE = Duration.ofSeconds(30);

  private JdbcClient jdbcClient;
  private OutboxRepository repository;

  @BeforeEach
  void setUp() {
    String dbName = "outbox_repo_" + UUID.randomUUID().toString().replace("-", "");
    DriverManagerDataSource dataSource =
        new DriverManagerDataSource(
            "jdbc:h2:mem:" + dbName + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
    new ResourceDatabasePopulator(new ClassPathResource("schema/domain_event.sql"))
        .execute(dataSource);

    this.jdbcClient = JdbcClient.create(dataSource);
    NamedParameterJdbcTemplate namedJdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
    TransactionTemplate transactionTemplate =
        new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    this.repository = new OutboxRepository(jdbcClient, namedJdbcTemplate, transactionTemplate);
  }

  @Test
  @DisplayName("claimPendingBatch 应严格按自增主键 id 升序抢占到期记录，过滤未到期记录")
  void shouldClaimPendingRecordsOrderedByIdAsc() {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    repository.insertAll(
        List.of(
            sampleRecord("EVT-1", "BIZ-A", now.minusSeconds(5)),
            sampleRecord("EVT-2", "BIZ-A", now.minusSeconds(2)),
            sampleRecord("EVT-FUTURE", "BIZ-A", now.plusSeconds(60))));

    List<OutboxEventRecord> batch = repository.claimPendingBatch(INSTANCE_A, now, LEASE, 10);

    assertThat(batch)
        .extracting(OutboxEventRecord::eventId)
        .containsExactly("EVT-1", "EVT-2");
    assertThat(batch.get(0).id()).isLessThan(batch.get(1).id());
    assertThat(batch).allMatch(r -> INSTANCE_A.equals(r.lockedBy()));
  }

  @Test
  @DisplayName("多实例并发抢占：实例 A 租约有效期内实例 B 无法重复捞取；租约过期后实例 B 可接管恢复")
  void shouldPreventDuplicateClaimAcrossInstancesAndRecoverAfterLeaseExpires() {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    repository.insert(sampleRecord("EVT-LEASE-1", "BIZ-A", now));

    // 1. 实例 A 成功抢占
    List<OutboxEventRecord> claimedByA = repository.claimPendingBatch(INSTANCE_A, now, LEASE, 10);
    assertThat(claimedByA).hasSize(1);

    // 2. 租约有效期内（+10s），实例 B 无法抢到同一批记录
    List<OutboxEventRecord> claimedByB =
        repository.claimPendingBatch(INSTANCE_B, now.plusSeconds(10), LEASE, 10);
    assertThat(claimedByB).isEmpty();

    // 3. 模拟实例 A 宕机导致租约过期（+31s），实例 B 自动接管
    List<OutboxEventRecord> recoveredByB =
        repository.claimPendingBatch(INSTANCE_B, now.plusSeconds(31), LEASE, 10);
    assertThat(recoveredByB)
        .extracting(OutboxEventRecord::eventId)
        .containsExactly("EVT-LEASE-1");
    assertThat(recoveredByB.getFirst().lockedBy()).isEqualTo(INSTANCE_B);
  }

  @Test
  @DisplayName("防队头饥饿与跨实例队头阻塞：BIZ-A 队头退避期间，BIZ-A 后续事件被阻断但 BIZ-B 正常捞取")
  void shouldIsolateBlockedBusinessIdWithoutStarvingOtherBusinessIds() {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    // BIZ-A 第 1 条失败退避中（+60s），第 2 条已到期（-1s）
    repository.insert(sampleRecord("EVT-A1-FAILED", "BIZ-A", now.plusSeconds(60)));
    repository.insert(sampleRecord("EVT-A2-WAITING", "BIZ-A", now.minusSeconds(1)));
    // BIZ-B 正常到期事件
    repository.insert(sampleRecord("EVT-B1-READY", "BIZ-B", now.minusSeconds(1)));

    List<OutboxEventRecord> batch = repository.claimPendingBatch(INSTANCE_B, now, LEASE, 10);

    // EVT-A2-WAITING 必须被 EVT-A1-FAILED 阻断，而 EVT-B1-READY 不受影响被正常捞出
    assertThat(batch)
        .extracting(OutboxEventRecord::eventId)
        .containsExactly("EVT-B1-READY");
  }

  @Test
  @DisplayName("releaseLeases 应释放指定记录的租约，使其可被立即重新捞取")
  void shouldReleaseLeasesForBlockedRemainingRecords() {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    repository.insert(sampleRecord("EVT-1", "BIZ-A", now));
    repository.insert(sampleRecord("EVT-2", "BIZ-A", now));

    List<OutboxEventRecord> claimed = repository.claimPendingBatch(INSTANCE_A, now, LEASE, 10);
    assertThat(claimed).hasSize(2);

    // 模拟第 1 条失败退避，释放第 2 条租约
    repository.markFailed(claimed.get(0).id(), INSTANCE_A, 1, now.plusSeconds(10), false, "err");
    repository.releaseLeases(List.of(claimed.get(1).id()), INSTANCE_A);

    Optional<String> lockedBy =
        jdbcClient
            .sql("SELECT locked_by FROM domain_event_outbox WHERE id = :id")
            .param("id", claimed.get(1).id())
            .query(String.class)
            .optional();
    assertThat(lockedBy).isEmpty();
  }

  @Test
  @DisplayName("markSent 应校验实例租约与状态乐观锁，重复标记或非持有者标记返回 false")
  void shouldMarkSentWithOptimisticAndLeaseLock() {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    repository.insert(sampleRecord("EVT-LOCK", "BIZ-A", now));
    long id = repository.claimPendingBatch(INSTANCE_A, now, LEASE, 1).getFirst().id();

    // 非持有者（INSTANCE_B）无权标记成功
    assertThat(repository.markSent(id, INSTANCE_B)).isFalse();
    // 持有者（INSTANCE_A）首次标记成功，重复标记返回 false
    assertThat(repository.markSent(id, INSTANCE_A)).isTrue();
    assertThat(repository.markSent(id, INSTANCE_A)).isFalse();
    assertThat(repository.claimPendingBatch(INSTANCE_A, now, LEASE, 10)).isEmpty();
  }

  @Test
  @DisplayName("markFailed 达到最大重试阈值时应标记为 DEAD，不再被 pending 扫描捞取")
  void shouldTransitionToDeadWhenMaxRetriesReached() {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    repository.insert(sampleRecord("EVT-DEAD", "BIZ-A", now));
    long id = repository.claimPendingBatch(INSTANCE_A, now, LEASE, 1).getFirst().id();

    // 1. 普通重试失败（释放租约）
    repository.markFailed(id, INSTANCE_A, 1, now.minusSeconds(1), false, "临时网络超时");
    OutboxEventRecord retried = repository.claimPendingBatch(INSTANCE_A, now, LEASE, 1).getFirst();
    assertThat(retried.retryCount()).isEqualTo(1);
    assertThat(retried.lastError()).isEqualTo("临时网络超时");

    // 2. 达到死信阈值
    repository.markFailed(id, INSTANCE_A, 6, now, true, "最终投递失败");
    assertThat(repository.claimPendingBatch(INSTANCE_A, now, LEASE, 10)).isEmpty();

    String status =
        jdbcClient
            .sql("SELECT status FROM domain_event_outbox WHERE id = :id")
            .param("id", id)
            .query(String.class)
            .single();
    assertThat(status).isEqualTo(OutboxEventRecord.STATUS_DEAD);
  }

  @Test
  @DisplayName("tryAcquireConsumeLock 首次返回 true，同一消费者重复抢锁返回 false")
  void shouldEnforceIdempotentConsumeLock() {
    assertThat(repository.tryAcquireConsumeLock("EVT-100", "OrderHandler", "BIZ-A")).isTrue();
    assertThat(repository.tryAcquireConsumeLock("EVT-100", "OrderHandler", "BIZ-A")).isFalse();
    assertThat(repository.tryAcquireConsumeLock("EVT-100", "AuditHandler", "BIZ-A")).isTrue();
  }

  @Test
  @DisplayName("deleteSentBefore 应仅清理指定时间之前的 SENT 记录，保留 PENDING 与 DEAD 记录")
  void shouldDeleteExpiredSentRecordsOnly() {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    repository.insert(sampleRecord("EVT-SENT-OLD", "BIZ-A", now));
    long id = repository.claimPendingBatch(INSTANCE_A, now, LEASE, 1).getFirst().id();
    repository.markSent(id, INSTANCE_A);

    // 将 updated_at 回拨 10 天
    jdbcClient
        .sql("UPDATE domain_event_outbox SET updated_at = :oldTime WHERE id = :id")
        .param("oldTime", java.sql.Timestamp.from(now.minus(10, ChronoUnit.DAYS)))
        .param("id", id)
        .update();

    repository.insert(sampleRecord("EVT-PENDING", "BIZ-A", now));

    int deleted = repository.deleteSentBefore(now.minus(7, ChronoUnit.DAYS), 100);
    assertThat(deleted).isEqualTo(1);

    List<String> remainingEventIds =
        jdbcClient
            .sql("SELECT event_id FROM domain_event_outbox")
            .query(String.class)
            .list();
    assertThat(remainingEventIds).containsExactly("EVT-PENDING");
  }

  private OutboxEventRecord sampleRecord(String eventId, String bizId, Instant nextRetryAt) {
    return new OutboxEventRecord(
        null,
        eventId,
        bizId,
        "com.alpha.DummyEvent",
        "{}",
        Instant.now().truncatedTo(ChronoUnit.MILLIS),
        null,
        OutboxEventRecord.STATUS_PENDING,
        0,
        nextRetryAt,
        null,
        null,
        null);
  }
}
