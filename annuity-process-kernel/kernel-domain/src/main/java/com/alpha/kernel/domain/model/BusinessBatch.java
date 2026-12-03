package com.alpha.kernel.domain.model;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.core.exception.DomainException;
import com.alpha.kernel.domain.event.KernelEvents;
import com.alpha.kernel.domain.exception.KernelError;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 业务批次聚合根：管理批量拆单子集、子单办理结果统计与整批状态流转。
 */
public class BusinessBatch extends AggregateRoot<KernelIds.BatchId> {

  private final String bizType;
  private final String customerCode;
  private final String productCode;
  private final String planCode;
  private final KernelEnums.OperationMode operationMode;
  private final String accountManagerCode;
  private final String operatorId;
  private final List<String> applyIds;
  private final Set<String> completedApplyIds;
  private final Set<String> failedApplyIds;
  private final Instant createdAt;

  private KernelEnums.BatchStatus status;
  private String cancelReason;

  private BusinessBatch(
      KernelIds.BatchId id,
      String bizType,
      String customerCode,
      String productCode,
      String planCode,
      KernelEnums.OperationMode operationMode,
      String accountManagerCode,
      String operatorId,
      KernelEnums.BatchStatus status,
      List<String> applyIds,
      Set<String> completedApplyIds,
      Set<String> failedApplyIds,
      String cancelReason,
      Instant createdAt) {
    super(id);
    this.bizType = bizType;
    this.customerCode = customerCode;
    this.productCode = productCode;
    this.planCode = planCode;
    this.operationMode = operationMode;
    this.accountManagerCode = accountManagerCode;
    this.operatorId = operatorId;
    this.status = status;
    this.applyIds = new ArrayList<>(applyIds == null ? List.of() : applyIds);
    this.completedApplyIds =
        new LinkedHashSet<>(completedApplyIds == null ? Set.of() : completedApplyIds);
    this.failedApplyIds = new LinkedHashSet<>(failedApplyIds == null ? Set.of() : failedApplyIds);
    this.cancelReason = cancelReason;
    this.createdAt = createdAt;
  }

  public static BusinessBatch create(
      KernelIds.BatchId id,
      String bizType,
      String customerCode,
      String productCode,
      String planCode,
      KernelEnums.OperationMode operationMode,
      String accountManagerCode,
      String operatorId) {
    Instant now = Instant.now();
    BusinessBatch batch =
        new BusinessBatch(
            id,
            bizType,
            customerCode,
            productCode,
            planCode,
            operationMode,
            accountManagerCode,
            operatorId,
            KernelEnums.BatchStatus.ACTIVE,
            List.of(),
            Set.of(),
            Set.of(),
            null,
            now);
    batch.registerEvent(
        new KernelEvents.BatchCreatedEvent(
            id.value(), now, bizType, customerCode, productCode, planCode, operatorId));
    return batch;
  }

  public static BusinessBatch reconstitute(
      KernelIds.BatchId id,
      String bizType,
      String customerCode,
      String productCode,
      String planCode,
      KernelEnums.OperationMode operationMode,
      String accountManagerCode,
      String operatorId,
      KernelEnums.BatchStatus status,
      List<String> applyIds,
      Set<String> completedApplyIds,
      Set<String> failedApplyIds,
      String cancelReason,
      Instant createdAt) {
    return new BusinessBatch(
        id,
        bizType,
        customerCode,
        productCode,
        planCode,
        operationMode,
        accountManagerCode,
        operatorId,
        status,
        applyIds,
        completedApplyIds,
        failedApplyIds,
        cancelReason,
        createdAt);
  }

  public void attachApply(String applyId) {
    if (status != KernelEnums.BatchStatus.ACTIVE) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    if (!applyIds.contains(applyId)) {
      applyIds.add(applyId);
    }
  }

  /**
   * 幂等记录子申请单最终办理结果，并在所有子单全部结束时自动推进整批状态完结。
   */
  public void recordApplyOutcome(String applyId, boolean succeeded) {
    if (!applyIds.contains(applyId)) {
      return;
    }
    if (completedApplyIds.contains(applyId) || failedApplyIds.contains(applyId)) {
      return;
    }
    if (succeeded) {
      completedApplyIds.add(applyId);
    } else {
      failedApplyIds.add(applyId);
    }

    if (status == KernelEnums.BatchStatus.ACTIVE
        && !applyIds.isEmpty()
        && completedApplyIds.size() + failedApplyIds.size() >= applyIds.size()) {
      this.status =
          failedApplyIds.isEmpty()
              ? KernelEnums.BatchStatus.COMPLETED
              : KernelEnums.BatchStatus.PARTIALLY_COMPLETED;
      registerEvent(
          new KernelEvents.BatchCompletedEvent(
              id().value(),
              Instant.now(),
              this.status.name(),
              applyIds.size(),
              completedApplyIds.size(),
              failedApplyIds.size()));
    }
  }

  /**
   * 整批作废（仅允许尚未办结的批次）。
   */
  public void cancel(String actorId, String reason) {
    if (status != KernelEnums.BatchStatus.ACTIVE) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION).withUserDetail("当前批次状态不允许作废");
    }
    this.status = KernelEnums.BatchStatus.CANCELLED;
    this.cancelReason = reason;
    registerEvent(new KernelEvents.BatchCancelledEvent(id().value(), Instant.now(), actorId, reason));
  }

  public String bizType() {
    return bizType;
  }

  public String customerCode() {
    return customerCode;
  }

  public String productCode() {
    return productCode;
  }

  public String planCode() {
    return planCode;
  }

  public KernelEnums.OperationMode operationMode() {
    return operationMode;
  }

  public String accountManagerCode() {
    return accountManagerCode;
  }

  public String operatorId() {
    return operatorId;
  }

  public KernelEnums.BatchStatus status() {
    return status;
  }

  public List<String> applyIds() {
    return List.copyOf(applyIds);
  }

  public Set<String> completedApplyIds() {
    return Set.copyOf(completedApplyIds);
  }

  public Set<String> failedApplyIds() {
    return Set.copyOf(failedApplyIds);
  }

  public String cancelReason() {
    return cancelReason;
  }

  public Instant createdAt() {
    return createdAt;
  }
}
