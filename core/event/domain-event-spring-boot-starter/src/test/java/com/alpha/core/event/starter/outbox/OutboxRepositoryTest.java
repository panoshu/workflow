package com.alpha.core.event.starter.outbox;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("OutboxRepository 数据库持久化与幂等锁测试")
class OutboxRepositoryTest {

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
    this.repository = new OutboxRepository(jdbcClient);
  }

  @Test
  @DisplayName("findPendingBatch 应严格按自增主键 id 升序返回到期记录，过滤未到期与已发送记录")
  void shouldFindPendingRecordsOrderedByIdAsc() {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    repository.insert(sampleRecord("EVT-1", "BIZ-A", now.minusSeconds(5)));
    repository.insert(sampleRecord("EVT-2", "BIZ-A", now.minusSeconds(2)));
    repository.insert(sampleRecord("EVT-FUTURE", "BIZ-A", now.plusSeconds(60))); // 未到重试时间

    List<OutboxEventRecord> batch = repository.findPendingBatch(now, 10);

    assertThat(batch)
        .extracting(OutboxEventRecord::eventId)
        .containsExactly("EVT-1", "EVT-2");
    assertThat(batch.get(0).id()).isLessThan(batch.get(1).id());
  }

  @Test
  @DisplayName("markSent 应具备乐观锁语义，重复标记返回 false")
  void shouldMarkSentWithOptimisticLock() {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    repository.insert(sampleRecord("EVT-LOCK", "BIZ-A", now));
    long id = repository.findPendingBatch(now, 1).getFirst().id();

    assertThat(repository.markSent(id)).isTrue();
    assertThat(repository.markSent(id)).isFalse();
    assertThat(repository.findPendingBatch(now, 10)).isEmpty();
  }

  @Test
  @DisplayName("markFailed 达到最大重试阈值时应标记为 DEAD，不再被 pending 扫描捞取")
  void shouldTransitionToDeadWhenMaxRetriesReached() {
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    repository.insert(sampleRecord("EVT-DEAD", "BIZ-A", now));
    long id = repository.findPendingBatch(now, 1).getFirst().id();

    // 1. 普通重试失败
    repository.markFailed(id, 1, now.minusSeconds(1), false, "临时网络超时");
    OutboxEventRecord retried = repository.findPendingBatch(now, 1).getFirst();
    assertThat(retried.retryCount()).isEqualTo(1);
    assertThat(retried.lastError()).isEqualTo("临时网络超时");

    // 2. 达到死信阈值
    repository.markFailed(id, 6, now, true, "最终投递失败");
    assertThat(repository.findPendingBatch(now, 10)).isEmpty();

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
    // 同一消费者重复消费同一事件 -> 幂等拦截
    assertThat(repository.tryAcquireConsumeLock("EVT-100", "OrderHandler", "BIZ-A")).isFalse();
    // 不同消费者消费同一事件 -> 允许独立消费
    assertThat(repository.tryAcquireConsumeLock("EVT-100", "AuditHandler", "BIZ-A")).isTrue();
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
        null);
  }
}
