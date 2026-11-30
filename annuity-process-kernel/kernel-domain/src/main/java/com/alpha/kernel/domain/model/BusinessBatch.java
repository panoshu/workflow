package com.alpha.kernel.domain.model;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.kernel.domain.event.KernelEvents;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class BusinessBatch extends AggregateRoot<KernelIds.BatchId> {
  private final String bizType;
  private final String customerCode;
  private final String productCode;
  private final String planCode;
  private final KernelEnums.OperationMode operationMode;
  private final String accountManagerCode;
  private final String operatorId;
  private final List<String> applyIds;
  private final Instant createdAt;

  private BusinessBatch(
      KernelIds.BatchId id, String bizType, String customerCode, String productCode,
      String planCode, KernelEnums.OperationMode operationMode, String accountManagerCode,
      String operatorId, List<String> applyIds, Instant createdAt) {
    super(id);
    this.bizType = bizType;
    this.customerCode = customerCode;
    this.productCode = productCode;
    this.planCode = planCode;
    this.operationMode = operationMode;
    this.accountManagerCode = accountManagerCode;
    this.operatorId = operatorId;
    this.applyIds = new ArrayList<>(applyIds == null ? List.of() : applyIds);
    this.createdAt = createdAt;
  }

  public static BusinessBatch create(
      KernelIds.BatchId id, String bizType, String customerCode, String productCode,
      String planCode, KernelEnums.OperationMode operationMode, String accountManagerCode,
      String operatorId) {
    Instant now = Instant.now();
    BusinessBatch batch = new BusinessBatch(
        id, bizType, customerCode, productCode, planCode, operationMode, accountManagerCode,
        operatorId, List.of(), now);
    batch.registerEvent(new KernelEvents.BatchCreatedEvent(
        id.value(), now, bizType, customerCode, productCode, planCode, operatorId));
    return batch;
  }

  public static BusinessBatch reconstitute(
      KernelIds.BatchId id, String bizType, String customerCode, String productCode,
      String planCode, KernelEnums.OperationMode operationMode, String accountManagerCode,
      String operatorId, List<String> applyIds, Instant createdAt) {
    return new BusinessBatch(
        id, bizType, customerCode, productCode, planCode, operationMode, accountManagerCode,
        operatorId, applyIds, createdAt);
  }

  public void attachApply(String applyId) {
    if (!applyIds.contains(applyId)) applyIds.add(applyId);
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

  public List<String> applyIds() {
    return List.copyOf(applyIds);
  }

  public Instant createdAt() {
    return createdAt;
  }
}
