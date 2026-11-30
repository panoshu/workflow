package com.alpha.kernel.domain.model;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.core.exception.DomainException;
import com.alpha.kernel.domain.event.KernelEvents;
import com.alpha.kernel.domain.exception.KernelError;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ApplyOrder extends AggregateRoot<KernelIds.ApplyId> {

  private final String batchId;
  private final String bizType;
  private final String customerCode;
  private final String productCode;
  private final String planCode;
  private final KernelEnums.OperationMode operationMode;
  private final String accountManagerCode;
  private final String operatorId;
  private final List<String> blockerMessages;
  private final List<String> warningMessages;
  private final List<String> materialFileIds;
  private final Instant createdAt;
  private String parsedDataFileId;
  private String errorReportFileId;
  private KernelEnums.ApplyStatus status;
  private boolean warningsConfirmed;
  private String acceptanceNo;
  private String receiptFileId;
  private String rejectReason;

  private ApplyOrder(
      KernelIds.ApplyId id, String batchId, String bizType, String customerCode,
      String productCode, String planCode, KernelEnums.OperationMode operationMode,
      String accountManagerCode, String operatorId, String parsedDataFileId, String errorReportFileId,
      KernelEnums.ApplyStatus status, List<String> blockerMessages,
      List<String> warningMessages, boolean warningsConfirmed,
      List<String> materialFileIds, String acceptanceNo, String receiptFileId,
      String rejectReason, Instant createdAt) {
    super(id);
    this.batchId = batchId;
    this.bizType = bizType;
    this.customerCode = customerCode;
    this.productCode = productCode;
    this.planCode = planCode;
    this.operationMode = operationMode;
    this.accountManagerCode = accountManagerCode;
    this.operatorId = operatorId;
    this.parsedDataFileId = parsedDataFileId;
    this.errorReportFileId = errorReportFileId;
    this.status = status;
    this.blockerMessages = new ArrayList<>(blockerMessages == null ? List.of() : blockerMessages);
    this.warningMessages = new ArrayList<>(warningMessages == null ? List.of() : warningMessages);
    this.warningsConfirmed = warningsConfirmed;
    this.materialFileIds = new ArrayList<>(materialFileIds == null ? List.of() : materialFileIds);
    this.acceptanceNo = acceptanceNo;
    this.receiptFileId = receiptFileId;
    this.rejectReason = rejectReason;
    this.createdAt = createdAt;
  }

  public static ApplyOrder create(
      KernelIds.ApplyId id, String batchId, String bizType, String customerCode,
      String productCode, String planCode, KernelEnums.OperationMode operationMode,
      String accountManagerCode, String operatorId, String parsedDataFileId) {
    Instant now = Instant.now();
    ApplyOrder order = new ApplyOrder(
        id, batchId, bizType, customerCode, productCode, planCode,
        operationMode, accountManagerCode, operatorId, parsedDataFileId, null,
        KernelEnums.ApplyStatus.DRAFT, List.of(), List.of(), false, List.of(),
        null, null, null, now);
    order.registerEvent(new KernelEvents.ApplyCreatedEvent(
        id.value(), now, batchId, bizType, planCode, parsedDataFileId, operatorId));
    return order;
  }

  public static ApplyOrder reconstitute(
      KernelIds.ApplyId id, String batchId, String bizType, String customerCode,
      String productCode, String planCode, KernelEnums.OperationMode operationMode,
      String accountManagerCode, String operatorId, String parsedDataFileId, String errorReportFileId,
      KernelEnums.ApplyStatus status, List<String> blockerMessages,
      List<String> warningMessages, boolean warningsConfirmed,
      List<String> materialFileIds, String acceptanceNo, String receiptFileId,
      String rejectReason, Instant createdAt) {
    return new ApplyOrder(
        id, batchId, bizType, customerCode, productCode, planCode,
        operationMode, accountManagerCode, operatorId, parsedDataFileId, errorReportFileId,
        status, blockerMessages, warningMessages, warningsConfirmed, materialFileIds,
        acceptanceNo, receiptFileId, rejectReason, createdAt);
  }

  /**
   * 表单解析存在合法性错误时，挂起等待用户下载错误明细 Excel 修正后重新上传。
   */
  public void markFormParseFailed(String errorReportFileId, int errorCount, String actorId) {
    this.errorReportFileId = errorReportFileId;
    transition("FORM_PARSE", KernelEnums.ApplyStatus.FORM_PARSE_FAILED, actorId,
        "表单校验存在 " + errorCount + " 行错误，请下载错误文件修正后重传");
  }

  /**
   * 用户修正表单并重新上传解析通过后，刷新 parsedDataFileId 并恢复为 DRAFT。
   */
  public void refreshParsedForm(String newParsedDataFileId, String actorId) {
    this.parsedDataFileId = newParsedDataFileId;
    this.errorReportFileId = null;
    this.blockerMessages.clear();
    transition("REUPLOAD_FORM", KernelEnums.ApplyStatus.DRAFT, actorId, "已重新上传并通过表单基础校验");
  }

  /**
   * 记录外部业务校验结果：
   * - 命中阻断规则 -> BLOCKED_FIX_REQUIRED（等待用户修改数据或处理前置业务后重新校验）
   * - 命中提示规则 -> CONFIRM_REQUIRED（等待用户阅读并确认）
   * - 全部通过 -> MATERIALS_PENDING（进入材料收集）
   */
  public void recordValidation(List<String> blockers, List<String> warnings, String actorId) {
    if (status != KernelEnums.ApplyStatus.DRAFT
        && status != KernelEnums.ApplyStatus.BLOCKED_FIX_REQUIRED
        && status != KernelEnums.ApplyStatus.LOCAL_VALIDATED) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    this.blockerMessages.clear();
    this.warningMessages.clear();
    if (blockers != null && !blockers.isEmpty()) {
      this.blockerMessages.addAll(blockers);
      transition("EXTERNAL_VALIDATE", KernelEnums.ApplyStatus.BLOCKED_FIX_REQUIRED, actorId,
          "触发阻断类业务规则: " + String.join("；", blockers));
      return;
    }
    if (warnings != null && !warnings.isEmpty()) {
      this.warningMessages.addAll(warnings);
      transition("EXTERNAL_VALIDATE", KernelEnums.ApplyStatus.CONFIRM_REQUIRED, actorId,
          "触发提示类业务规则待用户确认");
      return;
    }
    transition("EXTERNAL_VALIDATE", KernelEnums.ApplyStatus.MATERIALS_PENDING, actorId, "外部业务校验通过");
  }

  public void confirmWarnings(String actorId) {
    if (status != KernelEnums.ApplyStatus.CONFIRM_REQUIRED) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    this.warningsConfirmed = true;
    registerEvent(new KernelEvents.ApplyWarningConfirmedEvent(
        id().value(), Instant.now(), actorId, List.copyOf(warningMessages)));
    transition("CONFIRM_WARNING", KernelEnums.ApplyStatus.MATERIALS_PENDING, actorId, "用户已确认提示信息");
  }

  public void bindMaterials(List<String> fileIds, String actorId) {
    if (status != KernelEnums.ApplyStatus.MATERIALS_PENDING && status != KernelEnums.ApplyStatus.EXTERNAL_VALIDATED) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    this.materialFileIds.clear();
    if (fileIds != null) this.materialFileIds.addAll(fileIds);
    registerEvent(new KernelEvents.ApplyMaterialsBoundEvent(
        id().value(), Instant.now(), List.copyOf(materialFileIds), actorId));
    transition("MATERIAL_COLLECT", KernelEnums.ApplyStatus.READY_TO_SUBMIT, actorId, "证明材料已上传绑定");
  }

  public void markPendingApproval(String actorId) {
    if (status != KernelEnums.ApplyStatus.READY_TO_SUBMIT) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    transition("START_APPROVAL", KernelEnums.ApplyStatus.PENDING_APPROVAL, actorId, "进入提交前审核流程");
  }

  public void markApproved(String actorId) {
    if (status != KernelEnums.ApplyStatus.PENDING_APPROVAL) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    transition("APPROVAL_PASSED", KernelEnums.ApplyStatus.APPROVED, actorId, "审核全部通过");
  }

  public void markRejected(String actorId, String reason) {
    if (status != KernelEnums.ApplyStatus.PENDING_APPROVAL) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    this.rejectReason = reason;
    transition("APPROVAL_REJECTED", KernelEnums.ApplyStatus.REJECTED, actorId, "审核驳回: " + reason);
  }

  public void markAccepted(String acceptanceNo, String receiptFileId, String actorId) {
    if (status != KernelEnums.ApplyStatus.READY_TO_SUBMIT && status != KernelEnums.ApplyStatus.APPROVED) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    this.acceptanceNo = acceptanceNo;
    this.receiptFileId = receiptFileId;
    transition("SUBMIT_EXTERNAL", KernelEnums.ApplyStatus.ACCEPTED, actorId, "外部受理成功: " + acceptanceNo);
    registerEvent(new KernelEvents.ApplyAcceptedEvent(
        id().value(), Instant.now(), acceptanceNo, receiptFileId,
        List.copyOf(materialFileIds), Map.of("planCode", planCode, "bizType", bizType)));
  }

  public void rollbackTo(KernelEnums.ApplyStatus targetStatus, String stepCode, String actorId, String reason) {
    if (status.isInTransit() || status == KernelEnums.ApplyStatus.COMPLETED || status == KernelEnums.ApplyStatus.REJECTED) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    if (targetStatus == KernelEnums.ApplyStatus.DRAFT) {
      this.warningsConfirmed = false;
      this.blockerMessages.clear();
    }
    transition("ROLLBACK:" + stepCode, targetStatus, actorId, reason == null ? "回退上一步" : reason);
  }

  public void markCompleted(String externalResult) {
    if (!status.isInTransit()) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    transition("EXTERNAL_CALLBACK", KernelEnums.ApplyStatus.COMPLETED, "SYSTEM", "外部办理完成: " + externalResult);
    registerEvent(new KernelEvents.ApplyCompletedEvent(id().value(), Instant.now(), acceptanceNo, externalResult));
  }

  public KernelEnums.HumanActionType nextHumanAction() {
    return switch (status) {
      case DRAFT -> KernelEnums.HumanActionType.UPLOAD_OR_INPUT_DATA;
      case FORM_PARSE_FAILED -> KernelEnums.HumanActionType.DOWNLOAD_AND_FIX_FORM_ERRORS;
      case BLOCKED_FIX_REQUIRED -> KernelEnums.HumanActionType.FIX_BLOCKER_ISSUES;
      case CONFIRM_REQUIRED -> KernelEnums.HumanActionType.CONFIRM_WARNINGS;
      case MATERIALS_PENDING, EXTERNAL_VALIDATED -> KernelEnums.HumanActionType.UPLOAD_MATERIALS;
      case READY_TO_SUBMIT -> KernelEnums.HumanActionType.PREVIEW_AND_SUBMIT;
      case PENDING_APPROVAL -> KernelEnums.HumanActionType.APPROVE_OR_REJECT;
      case ACCEPTED, ARCHIVING -> KernelEnums.HumanActionType.NONE_IN_TRANSIT;
      case COMPLETED, REJECTED, APPROVED, LOCAL_VALIDATED -> KernelEnums.HumanActionType.NONE_FINISHED;
    };
  }

  private void transition(String stepCode, KernelEnums.ApplyStatus to, String actorId, String detail) {
    KernelEnums.ApplyStatus from = this.status;
    this.status = to;
    registerEvent(new KernelEvents.ApplyStepProgressedEvent(
        id().value(), Instant.now(), stepCode, from.name(), to.name(), actorId, detail));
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

  public String parsedDataFileId() {
    return parsedDataFileId;
  }

  public String errorReportFileId() {
    return errorReportFileId;
  }

  public KernelEnums.ApplyStatus status() {
    return status;
  }

  public List<String> blockerMessages() {
    return List.copyOf(blockerMessages);
  }

  public List<String> warningMessages() {
    return List.copyOf(warningMessages);
  }

  public boolean warningsConfirmed() {
    return warningsConfirmed;
  }

  public List<String> materialFileIds() {
    return List.copyOf(materialFileIds);
  }

  public String acceptanceNo() {
    return acceptanceNo;
  }

  public String receiptFileId() {
    return receiptFileId;
  }

  public String rejectReason() {
    return rejectReason;
  }

  public Instant createdAt() {
    return createdAt;
  }
}
