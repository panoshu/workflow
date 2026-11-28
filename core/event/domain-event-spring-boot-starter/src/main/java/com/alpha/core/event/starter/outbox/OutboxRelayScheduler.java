package com.alpha.core.event.starter.outbox;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.event.starter.transport.EventTransport;
import com.alpha.core.observability.api.BusinessIdContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 领域事件顺序投递调度器。
 *
 * <p>保序核心保证：
 * <ol>
 *   <li>严格按发件箱自增 id 升序扫描待投递记录。</li>
 *   <li>按 {@code businessId} 分组：不同 businessId 之间可并行投递，同一 businessId 内部严格按 id 升序串行执行。</li>
 *   <li>队头阻塞（Head-of-Line Blocking）：同一 businessId 下前序事件投递失败时，立即中止该 businessId 后续事件的投递，绝不乱序跳过。</li>
 * </ol>
 */
public class OutboxRelayScheduler {

  private static final Logger log = LoggerFactory.getLogger(OutboxRelayScheduler.class);

  private final OutboxRepository outboxRepository;
  private final EventTransport eventTransport;
  private final ObjectMapper objectMapper;
  private final BusinessIdContext businessIdContext;
  private final Executor relayExecutor;
  private final int batchSize;
  private final int maxRetries;
  private final Duration baseBackoff;

  private final ReentrantLock relayLock = new ReentrantLock();

  public OutboxRelayScheduler(
      OutboxRepository outboxRepository,
      EventTransport eventTransport,
      ObjectMapper objectMapper,
      BusinessIdContext businessIdContext,
      Executor relayExecutor,
      int batchSize,
      int maxRetries,
      Duration baseBackoff) {
    this.outboxRepository = outboxRepository;
    this.eventTransport = eventTransport;
    this.objectMapper = objectMapper;
    this.businessIdContext = businessIdContext;
    this.relayExecutor = relayExecutor;
    this.batchSize = batchSize;
    this.maxRetries = maxRetries;
    this.baseBackoff = baseBackoff;
  }

  /**
   * 事务提交后即时异步唤醒（非阻塞，若当前已在扫描则由当前扫描周期顺带处理）。
   */
  public void triggerAsync() {
    relayExecutor.execute(this::relayPendingEvents);
  }

  /**
   * 定时兜底轮询（默认每 2 秒扫描一次，防止进程重启或瞬时网络抖动遗留事件）。
   */
  @Scheduled(fixedDelayString = "${alpha.domain-event.outbox.poll-interval-ms:2000}")
  public void scheduledPoll() {
    relayPendingEvents();
  }

  public void relayPendingEvents() {
    if (!relayLock.tryLock()) {
      return;
    }
    try {
      while (true) {
        List<OutboxEventRecord> batch = outboxRepository.findPendingBatch(Instant.now(), batchSize);
        if (batch.isEmpty()) {
          break;
        }

        // 按 businessId 分组（LinkedHashMap 保持每个组内严格按 id ASC 排列）
        Map<String, List<OutboxEventRecord>> groupedByBiz = new LinkedHashMap<>();
        for (OutboxEventRecord record : batch) {
          groupedByBiz.computeIfAbsent(record.businessId(), k -> new ArrayList<>()).add(record);
        }

        // 不同 businessId 并行投递，单个 businessId 内部严格顺序执行
        List<CompletableFuture<Void>> futures =
            groupedByBiz.entrySet().stream()
                .map(
                    entry ->
                        CompletableFuture.runAsync(
                            () -> processSingleBusinessQueue(entry.getKey(), entry.getValue()),
                            relayExecutor))
                .toList();

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        if (batch.size() < batchSize) {
          break;
        }
      }
    } finally {
      relayLock.unlock();
    }
  }

  private void processSingleBusinessQueue(String businessId, List<OutboxEventRecord> orderedRecords) {
    boolean hasRealBizId = !OutboxEventRecord.DEFAULT_BUSINESS_ID.equals(businessId);

    for (OutboxEventRecord record : orderedRecords) {
      boolean success =
          hasRealBizId
              ? businessIdContext.callWith(businessId, () -> dispatchSingle(record))
              : dispatchSingle(record);

      if (!success) {
        // 队头阻塞：当前事件投递/消费失败，立即停止该 businessId 后续事件，防止后发先至乱序！
        log.warn(
            "同 businessId 序列前序事件投递失败，已触发队头阻塞暂停后续事件: businessId={}, blockedAtId={}",
            businessId,
            record.id());
        break;
      }
    }
  }

  private boolean dispatchSingle(OutboxEventRecord record) {
    try {
      DomainEvent event = deserialize(record);
      eventTransport.send(record, event);
      outboxRepository.markSent(record.id());
      log.debug(
          "领域事件顺序投递成功: id={}, eventId={}, type={}",
          record.id(),
          record.eventId(),
          record.eventType());
      return true;
    } catch (Exception ex) {
      int nextRetry = record.retryCount() + 1;
      boolean isDead = nextRetry >= maxRetries;
      // 指数退避: 1s, 2s, 4s, 8s...
      long backoffMillis = baseBackoff.toMillis() * (1L << Math.min(record.retryCount(), 10));
      Instant nextRetryAt = Instant.now().plusMillis(backoffMillis);

      outboxRepository.markFailed(record.id(), nextRetry, nextRetryAt, isDead, ex.getMessage());
      log.error(
          "领域事件投递异常 (retry={}/{}, dead={}): id={}, eventId={}",
          nextRetry,
          maxRetries,
          isDead,
          record.id(),
          record.eventId(),
          ex);
      return false;
    }
  }

  private DomainEvent deserialize(OutboxEventRecord record) throws Exception {
    Class<?> clazz = Class.forName(record.eventType());
    return (DomainEvent) objectMapper.readValue(record.payload(), clazz);
  }
}
