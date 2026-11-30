package com.alpha.kernel.application.step;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.kernel.domain.exception.KernelError;
import com.alpha.kernel.domain.model.*;
import com.alpha.kernel.domain.port.KernelPorts;
import com.alpha.kernel.domain.spi.ProcessStepHandler;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 内置步骤：多级角色/计划范围审批步骤（stepCode = APPROVAL）。
 */
@Component
public class ApprovalStepHandler implements ProcessStepHandler {

  public static final String STEP_CODE = "APPROVAL";

  private final IdGenerator idGenerator;
  private final DomainEventPublisher eventPublisher;
  private final KernelPorts.ApprovalInstanceRepository approvalRepository;
  private final KernelPorts.ApproverDirectoryPort approverDirectory;

  public ApprovalStepHandler(
      IdGenerator idGenerator,
      DomainEventPublisher eventPublisher,
      KernelPorts.ApprovalInstanceRepository approvalRepository,
      KernelPorts.ApproverDirectoryPort approverDirectory) {
    this.idGenerator = idGenerator;
    this.eventPublisher = eventPublisher;
    this.approvalRepository = approvalRepository;
    this.approverDirectory = approverDirectory;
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

    // 1. 首次进入审批步骤：解析审批人并创建进行中的 ApprovalInstance
    if (context.triggerMode() == TriggerMode.AUTO_ENTER) {
      List<ApprovalInstance.NodeSnapshot> snapshots = new ArrayList<>();
      for (ProcessRule.ApprovalNodeSpec spec : rule.approval().nodes()) {
        List<String> eligible =
            approverDirectory.resolveApprovers(
                spec.planScope(),
                order.customerCode(),
                order.productCode(),
                order.planCode(),
                spec.specificPlanCode(),
                spec.roleScope(),
                spec.roleCodes(),
                order.operatorId());
        if (eligible.isEmpty()) {
          throw new BusinessException(KernelError.NO_ELIGIBLE_APPROVER)
              .withUserDetail("节点" + spec.nodeOrder());
        }
        snapshots.add(
            new ApprovalInstance.NodeSnapshot(
                spec.nodeOrder(), spec.planScope(), spec.roleCodes(), eligible));
      }

      ApprovalInstance approval =
          ApprovalInstance.start(
              idGenerator.nextId(KernelIds.ApprovalId.class),
              order.id().value(),
              order.operatorId(),
              snapshots);
      approvalRepository.save(approval);
      eventPublisher.publishFrom(approval);

      ApprovalInstance.NodeSnapshot firstNode = snapshots.getFirst();
      return StepOutcome.suspendForHuman(
          buildApprovalAction(approval, firstNode),
          Map.of(
              "approvalId", approval.id().value(),
              "eligibleApprovers", firstNode.eligibleApprovers()));
    }

    // 2. 审批人提交决策（仅查询当前 PENDING 审批实例）
    ApprovalInstance approval =
        approvalRepository
            .findPendingByApplyId(order.id().value())
            .orElseThrow(() -> new BusinessException(KernelError.APPROVAL_NOT_FOUND));

    String decision = String.valueOf(context.inputs().getOrDefault("decision", "APPROVE"));
    String comment = String.valueOf(context.inputs().getOrDefault("comment", ""));

    if ("REJECT".equalsIgnoreCase(decision)) {
      approval.reject(context.actorId(), comment);
      approvalRepository.save(approval);
      eventPublisher.publishFrom(approval);
      order.reject(context.actorId(), comment);
      return StepOutcome.proceed(Map.of("approvalResult", "REJECTED"));
    }

    boolean allPassed = approval.approve(context.actorId(), comment);
    approvalRepository.save(approval);
    eventPublisher.publishFrom(approval);

    if (allPassed) {
      return StepOutcome.proceed(Map.of("approvalResult", "APPROVED"));
    }

    ApprovalInstance.NodeSnapshot nextNode = approval.nodes().get(approval.currentNodeIndex());
    return StepOutcome.suspendForHuman(
        buildApprovalAction(approval, nextNode),
        Map.of("eligibleApprovers", nextNode.eligibleApprovers()));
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

  private StepExecutionModels.HumanActionSpec buildApprovalAction(
      ApprovalInstance approval, ApprovalInstance.NodeSnapshot node) {
    return new StepExecutionModels.HumanActionSpec(
        "APPROVE_OR_REJECT",
        "待业务审批（第 " + node.nodeOrder() + " 级）",
        "请有权审批人复核单据并提交审批意见",
        node.eligibleApprovers(),
        null,
        Map.of(
            "approvalId", approval.id().value(),
            "currentNodeOrder", node.nodeOrder(),
            "eligibleApprovers", node.eligibleApprovers()));
  }
}
