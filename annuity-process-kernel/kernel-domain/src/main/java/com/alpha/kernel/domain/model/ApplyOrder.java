package com.alpha.kernel.domain.model;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.core.exception.DomainException;
import com.alpha.kernel.domain.event.KernelEvents;
import com.alpha.kernel.domain.exception.KernelError;

import java.time.Instant;
import java.util.*;

/**
 * 业务受理单聚合根：
 * 持有核心一等属性（acceptanceNo 等）+ 步骤游标 + 通用扩展黑板（attributes）+ 审计轨迹（trails）。
 */
public class ApplyOrder extends AggregateRoot<KernelIds.ApplyId> {

  private final String batchId;
  private final String bizType;
  private final String customerCode;
  private final String productCode;
  private final String planCode;
  private final KernelEnums.OperationMode operationMode;
  private final String accountManagerCode;
  private final String operatorId;
  private final List<String> configuredSteps;
  private final Map<String, Object> attributes;
  private final List<StepExecutionModels.StepTrail> trails;
  private final Instant createdAt;

  private int currentStepIndex;
  private StepExecutionModels.OrderLifecycleStatus status;
  private StepExecutionModels.HumanActionSpec pendingAction;
  private String waitingEventType;
  private String acceptanceNo;
  private String rejectReason;

  private ApplyOrder(
      KernelIds.ApplyId id,
      String batchId,
      String bizType,
      String customerCode,
      String productCode,
      String planCode,
      KernelEnums.OperationMode operationMode,
      String accountManagerCode,
      String operatorId,
      List<String> configuredSteps,
      int currentStepIndex,
      StepExecutionModels.OrderLifecycleStatus status,
      StepExecutionModels.HumanActionSpec pendingAction,
      String waitingEventType,
      String acceptanceNo,
      Map<String, Object> attributes,
      List<StepExecutionModels.StepTrail> trails,
      String rejectReason,
      Instant createdAt) {
    super(id);
    this.batchId = batchId;
    this.bizType = bizType;
    this.customerCode = customerCode;
    this.productCode = productCode;
    this.planCode = planCode;
    this.operationMode = operationMode;
    this.accountManagerCode = accountManagerCode;
    this.operatorId = operatorId;
    this.configuredSteps = List.copyOf(configuredSteps);
    this.currentStepIndex = currentStepIndex;
    this.status = status;
    this.pendingAction = pendingAction;
    this.waitingEventType = waitingEventType;
    this.acceptanceNo = acceptanceNo;
    this.attributes = new LinkedHashMap<>(attributes == null ? Map.of() : attributes);
    this.trails = new ArrayList<>(trails == null ? List.of() : trails);
    this.rejectReason = rejectReason;
    this.createdAt = createdAt;
  }

  public static ApplyOrder create(
      KernelIds.ApplyId id,
      String batchId,
      String bizType,
      String customerCode,
      String productCode,
      String planCode,
      KernelEnums.OperationMode operationMode,
      String accountManagerCode,
      String operatorId,
      List<String> configuredSteps,
      Map<String, Object> initialAttributes) {
    if (configuredSteps == null || configuredSteps.isEmpty()) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    Instant now = Instant.now();
    ApplyOrder order =
        new ApplyOrder(
            id,
            batchId,
            bizType,
            customerCode,
            productCode,
            planCode,
            operationMode,
            accountManagerCode,
            operatorId,
            configuredSteps,
            0,
            StepExecutionModels.OrderLifecycleStatus.RUNNING,
            null,
            null,
            null,
            initialAttributes,
            List.of(),
            null,
            now);
    String parsedFileId =
        initialAttributes != null && initialAttributes.get("parsedDataFileId") != null
            ? String.valueOf(initialAttributes.get("parsedDataFileId"))
            : null;
    order.registerEvent(
        new KernelEvents.ApplyCreatedEvent(
            id.value(), now, batchId, bizType, planCode, parsedFileId, operatorId));
    return order;
  }

  public static ApplyOrder reconstitute(
      KernelIds.ApplyId id,
      String batchId,
      String bizType,
      String customerCode,
      String productCode,
      String planCode,
      KernelEnums.OperationMode operationMode,
      String accountManagerCode,
      String operatorId,
      List<String> configuredSteps,
      int currentStepIndex,
      StepExecutionModels.OrderLifecycleStatus status,
      StepExecutionModels.HumanActionSpec pendingAction,
      String waitingEventType,
      String acceptanceNo,
      Map<String, Object> attributes,
      List<StepExecutionModels.StepTrail> trails,
      String rejectReason,
      Instant createdAt) {
    return new ApplyOrder(
        id,
        batchId,
        bizType,
        customerCode,
        productCode,
        planCode,
        operationMode,
        accountManagerCode,
        operatorId,
        configuredSteps,
        currentStepIndex,
        status,
        pendingAction,
        waitingEventType,
        acceptanceNo,
        attributes,
        trails,
        rejectReason,
        createdAt);
  }

  public String currentStepCode() {
    if (currentStepIndex < 0 || currentStepIndex >= configuredSteps.size()) {
      return "FINISHED";
    }
    return configuredSteps.get(currentStepIndex);
  }

  /**
   * 外部受理成功时受控写入一等核心属性 acceptanceNo（不可重复覆盖）。
   */
  public void assignAcceptanceNo(String acceptanceNo) {
    if (acceptanceNo == null || acceptanceNo.isBlank()) {
      throw new DomainException(KernelError.EXTERNAL_CALL_FAILED).withUserDetail("外部受理编号不能为空");
    }
    if (this.acceptanceNo != null && !this.acceptanceNo.equals(acceptanceNo)) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION).withUserDetail("受理编号已锁定，不可篡改");
    }
    this.acceptanceNo = acceptanceNo;
  }

  public void putAttributes(Map<String, Object> outputs) {
    if (outputs != null && !outputs.isEmpty()) {
      this.attributes.putAll(outputs);
    }
  }

  public boolean completeCurrentStepAndAdvance(Map<String, Object> outputs, String actorId) {
    ensureActive();
    putAttributes(outputs);
    String finishedStep = currentStepCode();
    StepExecutionModels.OrderLifecycleStatus prevStatus = this.status;
    this.pendingAction = null;
    this.waitingEventType = null;

    if (currentStepIndex + 1 >= configuredSteps.size()) {
      this.status = StepExecutionModels.OrderLifecycleStatus.COMPLETED;
      recordTrail(finishedStep, "STEP_COMPLETED", prevStatus, this.status, actorId, "末节点完成，流程办结");
      registerEvent(
          new KernelEvents.ApplyStepProgressedEvent(
              id().value(),
              Instant.now(),
              finishedStep,
              prevStatus.name(),
              this.status.name(),
              actorId,
              "流程办结"));
      registerEvent(
          new KernelEvents.ApplyCompletedEvent(
              id().value(), Instant.now(), batchId, acceptanceNo, "COMPLETED"));
      return false;
    }

    this.currentStepIndex++;
    this.status = StepExecutionModels.OrderLifecycleStatus.RUNNING;
    String nextStep = currentStepCode();
    recordTrail(
        finishedStep, "STEP_ADVANCED", prevStatus, this.status, actorId, "流转至下一步: " + nextStep);
    registerEvent(
        new KernelEvents.ApplyStepProgressedEvent(
            id().value(),
            Instant.now(),
            finishedStep,
            prevStatus.name(),
            this.status.name(),
            actorId,
            "进入步骤: " + nextStep));
    return true;
  }

  public void suspendForHuman(
      StepExecutionModels.HumanActionSpec action, Map<String, Object> outputs, String actorId) {
    ensureActive();
    putAttributes(outputs);
    StepExecutionModels.OrderLifecycleStatus prevStatus = this.status;
    this.status = StepExecutionModels.OrderLifecycleStatus.WAITING_HUMAN;
    this.pendingAction = action;
    this.waitingEventType = null;
    recordTrail(
        currentStepCode(),
        "SUSPEND_HUMAN",
        prevStatus,
        this.status,
        actorId,
        action.actionType() + ": " + action.title());
    registerEvent(
        new KernelEvents.ApplyStepProgressedEvent(
            id().value(),
            Instant.now(),
            currentStepCode(),
            prevStatus.name(),
            this.status.name(),
            actorId,
            action.title()));
  }

  public void suspendForAsync(
      String expectedEventType, Map<String, Object> outputs, String actorId) {
    ensureActive();
    putAttributes(outputs);
    StepExecutionModels.OrderLifecycleStatus prevStatus = this.status;
    this.status = StepExecutionModels.OrderLifecycleStatus.WAITING_ASYNC;
    this.waitingEventType = expectedEventType;
    this.pendingAction = null;
    recordTrail(
        currentStepCode(),
        "SUSPEND_ASYNC",
        prevStatus,
        this.status,
        actorId,
        "等待异步事件: " + expectedEventType);
    registerEvent(
        new KernelEvents.ApplyStepProgressedEvent(
            id().value(),
            Instant.now(),
            currentStepCode(),
            prevStatus.name(),
            this.status.name(),
            actorId,
            "等待异步事件: " + expectedEventType));
  }

  public void blockAtCurrentStep(List<String> blockers, String errorFileId, String actorId) {
    ensureActive();
    StepExecutionModels.OrderLifecycleStatus prevStatus = this.status;
    this.status = StepExecutionModels.OrderLifecycleStatus.WAITING_HUMAN;
    this.pendingAction =
        new StepExecutionModels.HumanActionSpec(
            "FIX_BLOCKER_ISSUES",
            "业务校验阻断",
            "存在阻断性问题，请修正后重试",
            blockers,
            errorFileId,
            Map.of());
    recordTrail(
        currentStepCode(),
        "STEP_BLOCKED",
        prevStatus,
        this.status,
        actorId,
        String.join("；", blockers));
  }

  public void rollbackToStepIndex(int targetIndex, String actorId, String reason) {
    if (status.isTerminal()
        || status == StepExecutionModels.OrderLifecycleStatus.WAITING_ASYNC
        || acceptanceNo != null
        || targetIndex < 0
        || targetIndex >= currentStepIndex) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION)
          .withUserDetail("当前阶段不允许回退");
    }
    String fromStep = currentStepCode();
    StepExecutionModels.OrderLifecycleStatus prevStatus = this.status;
    this.currentStepIndex = targetIndex;
    this.status = StepExecutionModels.OrderLifecycleStatus.RUNNING;
    this.pendingAction = null;
    this.waitingEventType = null;
    String toStep = currentStepCode();
    recordTrail(
        fromStep,
        "STEP_ROLLBACK",
        prevStatus,
        this.status,
        actorId,
        "回退至步骤 " + toStep + (reason != null ? (": " + reason) : ""));
    registerEvent(
        new KernelEvents.ApplyStepProgressedEvent(
            id().value(),
            Instant.now(),
            fromStep,
            prevStatus.name(),
            this.status.name(),
            actorId,
            "回退至步骤: " + toStep));
  }

  public void reject(String actorId, String reason) {
    if (status.isTerminal()) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    StepExecutionModels.OrderLifecycleStatus prevStatus = this.status;
    this.status = StepExecutionModels.OrderLifecycleStatus.REJECTED;
    this.rejectReason = reason;
    this.pendingAction = null;
    this.waitingEventType = null;
    recordTrail(currentStepCode(), "ORDER_REJECTED", prevStatus, this.status, actorId, reason);
    registerEvent(
        new KernelEvents.ApplyStepProgressedEvent(
            id().value(),
            Instant.now(),
            currentStepCode(),
            prevStatus.name(),
            this.status.name(),
            actorId,
            "单据终止: " + reason));
    registerEvent(
        new KernelEvents.ApplyRejectedEvent(
            id().value(), Instant.now(), batchId, actorId, reason));
  }

  private void ensureActive() {
    if (status.isTerminal()) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
  }

  private void recordTrail(
      String stepCode,
      String action,
      StepExecutionModels.OrderLifecycleStatus from,
      StepExecutionModels.OrderLifecycleStatus to,
      String actorId,
      String detail) {
    trails.add(
        new StepExecutionModels.StepTrail(
            currentStepIndex,
            stepCode,
            action,
            from.name(),
            to.name(),
            actorId,
            detail,
            Instant.now()));
  }

  public String batchId() {
    return batchId;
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

  public List<String> configuredSteps() {
    return configuredSteps;
  }

  public int currentStepIndex() {
    return currentStepIndex;
  }

  public StepExecutionModels.OrderLifecycleStatus status() {
    return status;
  }

  public StepExecutionModels.HumanActionSpec pendingAction() {
    return pendingAction;
  }

  public String waitingEventType() {
    return waitingEventType;
  }

  public String acceptanceNo() {
    return acceptanceNo;
  }

  public void mergeAttributes(Map<String, Object> extra) {
    if (extra != null && !extra.isEmpty()) {
      this.attributes.putAll(extra);
    }
  }

  public Map<String, Object> attributes() {
    return Collections.unmodifiableMap(attributes);
  }

  public List<StepExecutionModels.StepTrail> trails() {
    return List.copyOf(trails);
  }

  public String rejectReason() {
    return rejectReason;
  }

  public Instant createdAt() {
    return createdAt;
  }
}
