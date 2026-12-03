package com.alpha.kernel.application.step;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.kernel.application.approval.ApprovalPathPlanner;
import com.alpha.kernel.domain.exception.KernelError;
import com.alpha.kernel.domain.model.*;
import com.alpha.kernel.domain.port.KernelPorts;
import com.alpha.kernel.domain.spi.ProcessStepHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 内置步骤：多级角色/机构范围审批步骤（stepCode = APPROVAL）。
 * <ul>
 *   <li>支持同机构互审/管理审批、同级平行兄弟机构（默认或签）、上级逐级/指定层级、指定机构及总部审批；</li>
 *   <li>每级均需人工确认，不跳过跨级同一人；</li>
 *   <li>节点仅固化目标机构与角色规则，运行时通过 {@link KernelPorts.ApprovalUserQueryPort} 动态校验人员资格；</li>
 *   <li>审批驳回同时支持“终止单据（REJECT / REJECT_TERMINATE）”与“退回申请人修改重提（RETURN / RETURN_TO_APPLICANT）”。</li>
 * </ul>
 */
@Component
public class ApprovalStepHandler implements ProcessStepHandler {

  public static final String STEP_CODE = "APPROVAL";

  private final IdGenerator idGenerator;
  private final DomainEventPublisher eventPublisher;
  private final KernelPorts.ApprovalInstanceRepository approvalRepository;
  private final ApprovalPathPlanner pathPlanner;
  private final KernelPorts.ApprovalUserQueryPort userQueryPort;

  @Autowired
  public ApprovalStepHandler(
      IdGenerator idGenerator,
      DomainEventPublisher eventPublisher,
      KernelPorts.ApprovalInstanceRepository approvalRepository,
      ApprovalPathPlanner pathPlanner,
      KernelPorts.ApprovalUserQueryPort userQueryPort) {
    this.idGenerator = idGenerator;
    this.eventPublisher = eventPublisher;
    this.approvalRepository = approvalRepository;
    this.pathPlanner = pathPlanner;
    this.userQueryPort = userQueryPort;
  }

  @Override
  public String stepCode() {
    return STEP_CODE;
  }

  @Override
  public StepOutcome execute(StepContext context) {
    ApplyOrder order = context.order();
    ProcessRule rule = context.rule();

    if (!rule.requiresApproval()) {
      return StepOutcome.proceed(Map.of("approvalSkipped", true));
    }

    // 1. 首次进入或回退重进审批步骤：规划并固化目标机构节点序列，创建 PENDING ApprovalInstance
    if (context.triggerMode() == TriggerMode.AUTO_ENTER
        || context.triggerMode() == TriggerMode.ROLLBACK_LANDED) {
      List<ApprovalInstance.NodeSnapshot> snapshots =
          pathPlanner.planNodes(
              rule.approval(),
              order.customerCode(),
              order.productCode(),
              order.planCode(),
              order.operatorId());

      ApprovalInstance approval =
          ApprovalInstance.start(
              idGenerator.nextId(KernelIds.ApprovalId.class),
              order.id().value(),
              order.operatorId(),
              snapshots);
      approvalRepository.save(approval);
      eventPublisher.publishFrom(approval);

      ApprovalInstance.NodeSnapshot firstNode = snapshots.getFirst();
      List<String> firstEligible = resolveLiveEligible(firstNode);
      return StepOutcome.suspendForHuman(
          buildApprovalAction(approval, firstNode, firstEligible),
          Map.of(
              "approvalId", approval.id().value(),
              "eligibleApprovers", firstEligible));
    }

    // 2. 审批人提交决策（仅查询当前 PENDING 审批实例）
    ApprovalInstance approval =
        approvalRepository
            .findPendingByApplyId(order.id().value())
            .orElseThrow(() -> new BusinessException(KernelError.APPROVAL_NOT_FOUND));

    ApprovalInstance.NodeSnapshot currentNode = approval.currentPendingNode();
    boolean authorized = isAuthorizedForNode(currentNode, context.actorId());

    String decision = String.valueOf(context.inputs().getOrDefault("decision", "APPROVE"));
    String comment = String.valueOf(context.inputs().getOrDefault("comment", ""));

    // 2A. 退回申请人修改后重提（RETURN / RETURN_TO_APPLICANT）
    if ("RETURN".equalsIgnoreCase(decision)
        || KernelEnums.RejectAction.RETURN_TO_APPLICANT.name().equalsIgnoreCase(decision)) {
      int targetStepIndex = resolveReturnStepIndex(order, rule);
      String returnStepCode = order.configuredSteps().get(targetStepIndex);
      approval.returnToApplicant(context.actorId(), comment, returnStepCode, authorized);
      approvalRepository.save(approval);
      eventPublisher.publishFrom(approval);
      return StepOutcome.rollbackToStep(
          targetStepIndex,
          "审批退回修改: " + comment,
          Map.of(
              "approvalResult", "RETURNED",
              "returnStepCode", returnStepCode,
              "returnReason", comment));
    }

    // 2B. 审批驳回并终止单据（REJECT / REJECT_TERMINATE）
    if ("REJECT".equalsIgnoreCase(decision)
        || KernelEnums.RejectAction.REJECT_TERMINATE.name().equalsIgnoreCase(decision)) {
      approval.reject(context.actorId(), comment, authorized);
      approvalRepository.save(approval);
      eventPublisher.publishFrom(approval);
      order.reject(context.actorId(), comment);
      return StepOutcome.proceed(Map.of("approvalResult", "REJECTED"));
    }

    // 2C. 审批通过当前节点（每级均需人工确认，不自动跳过）
    boolean allPassed = approval.approve(context.actorId(), comment, authorized);
    approvalRepository.save(approval);
    eventPublisher.publishFrom(approval);

    if (allPassed) {
      return StepOutcome.proceed(Map.of("approvalResult", "APPROVED"));
    }

    ApprovalInstance.NodeSnapshot nextNode = approval.currentPendingNode();
    List<String> nextEligible = resolveLiveEligible(nextNode);
    return StepOutcome.suspendForHuman(
        buildApprovalAction(approval, nextNode, nextEligible),
        Map.of("eligibleApprovers", nextEligible));
  }

  @Override
  public void onRollback(StepContext context) {
    approvalRepository
        .findPendingByApplyId(context.order().id().value())
        .ifPresent(
            approval -> {
              approval.cancel(context.actorId(), "申请人退回上一步修改，作废当前审批流程");
              approvalRepository.save(approval);
              eventPublisher.publishFrom(approval);
            });
  }

  private boolean isAuthorizedForNode(ApprovalInstance.NodeSnapshot node, String actorId) {
    if (node.targetOrgIds() != null && !node.targetOrgIds().isEmpty()) {
      return userQueryPort.isUserEligible(node.toEligibilityQuery(), actorId);
    }
    return (node.eligibleApprovers() != null && node.eligibleApprovers().contains(actorId))
        || userQueryPort.isUserEligible(node.toEligibilityQuery(), actorId);
  }

  private List<String> resolveLiveEligible(ApprovalInstance.NodeSnapshot node) {
    List<String> live = userQueryPort.listCurrentEligibleUserIds(node.toEligibilityQuery());
    if (!live.isEmpty()) {
      return live;
    }
    return node.eligibleApprovers() != null ? node.eligibleApprovers() : List.of();
  }

  private int resolveReturnStepIndex(ApplyOrder order, ProcessRule rule) {
    int currentIdx = order.currentStepIndex();
    if (currentIdx <= 0) {
      throw new BusinessException(KernelError.INVALID_STATE_TRANSITION)
          .withUserDetail("当前审批为首步，无前置步骤可退回");
    }
    String configuredReturnStep = rule.approval() != null ? rule.approval().returnStepCode() : null;
    if (configuredReturnStep != null && !configuredReturnStep.isBlank()) {
      for (int i = currentIdx - 1; i >= 0; i--) {
        if (configuredReturnStep.equals(order.configuredSteps().get(i))) {
          return i;
        }
      }
    }
    return currentIdx - 1;
  }

  private StepExecutionModels.HumanActionSpec buildApprovalAction(
      ApprovalInstance approval,
      ApprovalInstance.NodeSnapshot node,
      List<String> liveEligible) {
    String label =
        node.nodeName() != null && !node.nodeName().isBlank()
            ? "待业务审批（第 " + node.nodeOrder() + " 级 - " + node.nodeName() + "）"
            : "待业务审批（第 " + node.nodeOrder() + " 级）";
    return new StepExecutionModels.HumanActionSpec(
        "APPROVE_OR_REJECT",
        label,
        "请有权审批人复核单据并提交审批意见（支持通过、驳回终止或退回申请人修改）",
        liveEligible,
        null,
        Map.of(
            "approvalId", approval.id().value(),
            "currentNodeOrder", node.nodeOrder(),
            "nodeName", node.nodeName() != null ? node.nodeName() : "",
            "targetScope", node.effectiveScopeLabel(),
            "targetOrgIds", node.targetOrgIds() != null ? node.targetOrgIds() : List.of(),
            "roleCodes", node.roleCodes() != null ? node.roleCodes() : List.of(),
            "signMode", node.signMode() != null ? node.signMode().name() : "ANY",
            "eligibleApprovers", liveEligible));
  }
}
