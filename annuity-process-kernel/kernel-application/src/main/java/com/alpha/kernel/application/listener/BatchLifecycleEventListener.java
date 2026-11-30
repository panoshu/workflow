package com.alpha.kernel.application.listener;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.kernel.domain.event.KernelEvents;
import com.alpha.kernel.domain.model.KernelIds;
import com.alpha.kernel.domain.port.KernelPorts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 批次生命周期领域事件监听器：
 * 监听子受理单完成或驳回终止事件，切换业务上下文为父级 BatchId，
 * 幂等更新批次统计并在全部子单结束时发布 BatchCompletedEvent。
 */
@Component
public class BatchLifecycleEventListener {

  private static final Logger log = LoggerFactory.getLogger(BatchLifecycleEventListener.class);

  private final KernelPorts.BusinessBatchRepository batchRepository;
  private final DomainEventPublisher eventPublisher;
  private final BusinessIdContext businessIdContext;

  public BatchLifecycleEventListener(
      KernelPorts.BusinessBatchRepository batchRepository,
      DomainEventPublisher eventPublisher,
      BusinessIdContext businessIdContext) {
    this.batchRepository = batchRepository;
    this.eventPublisher = eventPublisher;
    this.businessIdContext = businessIdContext;
  }

  @EventListener
  @Transactional(rollbackFor = Exception.class)
  public void onApplyCompleted(KernelEvents.ApplyCompletedEvent event) {
    updateBatchOutcome(event.batchId(), event.aggregateId(), true);
  }

  @EventListener
  @Transactional(rollbackFor = Exception.class)
  public void onApplyRejected(KernelEvents.ApplyRejectedEvent event) {
    updateBatchOutcome(event.batchId(), event.aggregateId(), false);
  }

  private void updateBatchOutcome(String batchId, String applyId, boolean succeeded) {
    if (batchId == null || batchId.isBlank()) {
      return;
    }
    KernelIds.BatchId bid = new KernelIds.BatchId(batchId);
    // 将当前 BusinessId 上下文从子单 ApplyId 切换为父级 BatchId，确保日志与 Outbox 事件按批次归集
    businessIdContext.runWith(
        bid,
        () ->
            batchRepository
                .findById(bid)
                .ifPresent(
                    batch -> {
                      batch.recordApplyOutcome(applyId, succeeded);
                      batchRepository.save(batch);
                      eventPublisher.publishFrom(batch);
                      log.info(
                          "批次子单进度更新: batchId={}, applyId={}, succeeded={}, batchStatus={}, completed={}/{}",
                          batchId,
                          applyId,
                          succeeded,
                          batch.status(),
                          batch.completedApplyIds().size(),
                          batch.applyIds().size());
                    }));
  }
}
