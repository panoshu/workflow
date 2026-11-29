package com.alpha.core.event.starter.outbox;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.event.starter.transport.EventTransport;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.TraceContextCodec;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.util.StringUtils;

import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 领域事件顺序投递调度器（多实例分布式安全版）。
 */
public class OutboxRelayScheduler {

  private static final Logger log = LoggerFactory.getLogger(OutboxRelayScheduler.class);
  private static final String INSTRUMENTATION_NAME = "com.alpha.core.event.outbox";

  private final OutboxRepository outboxRepository;
  private final EventTransport eventTransport;
  private final ObjectMapper objectMapper;
  private final BusinessIdContext businessIdContext;
  private final DomainEventTypeResolver typeResolver;
  private final Executor relayExecutor;
  private final int batchSize;
  private final int maxRetries;
  private final Duration baseBackoff;
  private final Duration lockLease;
  private final int retentionDays;
  private final String instanceId;

  private final ReentrantLock relayLock = new ReentrantLock();
  private final AtomicBoolean triggerPending = new AtomicBoolean(false);

  public OutboxRelayScheduler(
      OutboxRepository outboxRepository,
      EventTransport eventTransport,
      ObjectMapper objectMapper,
      BusinessIdContext businessIdContext,
      DomainEventTypeResolver typeResolver,
      Executor relayExecutor,
      int batchSize,
      int maxRetries,
      Duration baseBackoff,
      Duration lockLease,
      int retentionDays) {
    this.outboxRepository = outboxRepository;
    this.eventTransport = eventTransport;
    this.objectMapper = objectMapper;
    this.businessIdContext = businessIdContext;
    this.typeResolver = typeResolver;
    this.relayExecutor = relayExecutor;
    this.batchSize = batchSize;
    this.maxRetries = maxRetries;
    this.baseBackoff = baseBackoff;
    this.lockLease = lockLease;
    this.retentionDays = retentionDays;
    this.instanceId = resolveInstanceId();
  }

  /**
   * 事务提交后即时异步唤醒（使用 AtomicBoolean 合并高并发唤醒信号，防止线程池队列空转溢出）。
   */
  public void triggerAsync() {
    if (triggerPending.compareAndSet(false, true)) {
      relayExecutor.execute(
          () -> {
            triggerPending.set(false);
            relayPendingEvents();
          });
    }
  }

  @Scheduled(fixedDelayString = "${alpha.domain-event.outbox.poll-interval-ms:2000}")
  public void scheduledPoll() {
    relayPendingEvents();
  }

  @Scheduled(cron = "${alpha.domain-event.outbox.cleanup-cron:0 0 3 * * ?}")
  public void scheduledCleanup() {
    if (retentionDays <= 0) {
      return;
    }
    Instant threshold = Instant.now().minus(retentionDays, ChronoUnit.DAYS);
    int totalDeleted = 0;
    int deleted;
    do {
      deleted = outboxRepository.deleteSentBefore(threshold, 1000);
      totalDeleted += deleted;
    } while (deleted == 1000);

    if (totalDeleted > 0) {
      log.info("Outbox 历史已投递事件清理完成: deletedCount={}, retentionDays={}", totalDeleted, retentionDays);
    }
  }

  public void relayPendingEvents() {
    if (!relayLock.tryLock()) {
      return;
    }
    try {
      while (true) {
        List<OutboxEventRecord> batch =
            outboxRepository.claimPendingBatch(instanceId, Instant.now(), lockLease, batchSize);
        if (batch.isEmpty()) {
          break;
        }

        Map<String, List<OutboxEventRecord>> groupedByBiz = new LinkedHashMap<>();
        for (OutboxEventRecord record : batch) {
          groupedByBiz.computeIfAbsent(record.businessId(), k -> new ArrayList<>()).add(record);
        }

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
      // 若扫描期间又有新事务提交触发了信号，再补一轮扫描防止漏触发
      if (triggerPending.getAndSet(false)) {
        relayExecutor.execute(this::relayPendingEvents);
      }
    }
  }

  private void processSingleBusinessQueue(String businessId, List<OutboxEventRecord> orderedRecords) {
    boolean hasRealBizId = !OutboxEventRecord.DEFAULT_BUSINESS_ID.equals(businessId);

    for (int i = 0; i < orderedRecords.size(); i++) {
      OutboxEventRecord record = orderedRecords.get(i);
      boolean success =
          hasRealBizId
              ? businessIdContext.callWith(businessId, () -> dispatchWithTrace(record))
              : dispatchWithTrace(record);

      if (!success) {
        log.warn(
            "同 businessId 序列前序事件投递失败，已触发队头阻塞暂停后续事件: businessId={}, blockedAtId={}",
            businessId,
            record.id());
        // 释放同批次中排在失败事件之后的租约，避免阻塞恢复后还要等待租约过期
        if (i + 1 < orderedRecords.size()) {
          List<Long> remainingIds =
              orderedRecords.subList(i + 1, orderedRecords.size()).stream()
                  .map(OutboxEventRecord::id)
                  .toList();
          outboxRepository.releaseLeases(remainingIds, instanceId);
        }
        break;
      }
    }
  }

  private boolean dispatchWithTrace(OutboxEventRecord record) {
    Context parentContext = TraceContextCodec.extractFromTraceParent(record.traceParent());
    Tracer tracer = GlobalOpenTelemetry.getTracer(INSTRUMENTATION_NAME);
    Span span =
        tracer
            .spanBuilder("outbox.relay " + record.eventType())
            .setParent(parentContext)
            .setSpanKind(SpanKind.PRODUCER)
            .setAttribute("messaging.message.id", record.eventId())
            .setAttribute("alpha.business_id", record.businessId())
            .startSpan();

    try (Scope ignored = span.makeCurrent()) {
      // 将当前新的 Span traceparent 注入传给下游 Transport，打通完整调用树
      String currentTraceParent = TraceContextCodec.injectTraceParent();
      OutboxEventRecord tracedRecord =
          StringUtils.hasText(currentTraceParent)
              ? new OutboxEventRecord(
              record.id(),
              record.eventId(),
              record.businessId(),
              record.eventType(),
              record.payload(),
              record.occurredAt(),
              currentTraceParent,
              record.status(),
              record.retryCount(),
              record.nextRetryAt(),
              record.lastError(),
              record.lockedBy(),
              record.lockedUntil())
              : record;

      DomainEvent event = deserialize(tracedRecord);
      eventTransport.send(tracedRecord, event);
      outboxRepository.markSent(tracedRecord.id(), instanceId);
      span.setStatus(StatusCode.OK);
      log.debug(
          "领域事件顺序投递成功: id={}, eventId={}, type={}",
          tracedRecord.id(),
          tracedRecord.eventId(),
          tracedRecord.eventType());
      return true;
    } catch (Exception ex) {
      span.recordException(ex);
      span.setStatus(StatusCode.ERROR, ex.getMessage());

      int nextRetry = record.retryCount() + 1;
      boolean isDead = nextRetry >= maxRetries;
      long backoffMillis = baseBackoff.toMillis() * (1L << Math.min(record.retryCount(), 10));
      Instant nextRetryAt = Instant.now().plusMillis(backoffMillis);

      outboxRepository.markFailed(
          record.id(), instanceId, nextRetry, nextRetryAt, isDead, ex.getMessage());
      log.error(
          "领域事件投递异常 (retry={}/{}, dead={}): id={}, eventId={}",
          nextRetry,
          maxRetries,
          isDead,
          record.id(),
          record.eventId(),
          ex);
      return false;
    } finally {
      span.end();
    }
  }

  private DomainEvent deserialize(OutboxEventRecord record) throws Exception {
    Class<? extends DomainEvent> clazz = typeResolver.resolveEventClass(record.eventType());
    return objectMapper.readValue(record.payload(), clazz);
  }

  private static String resolveInstanceId() {
    try {
      String host = InetAddress.getLocalHost().getHostName();
      return host + "-" + UUID.randomUUID().toString().substring(0, 8);
    } catch (Exception e) {
      return "node-" + UUID.randomUUID().toString().substring(0, 8);
    }
  }
}
