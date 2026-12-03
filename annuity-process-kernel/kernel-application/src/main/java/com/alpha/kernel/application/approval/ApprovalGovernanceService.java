package com.alpha.kernel.application.approval;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.exception.BusinessException;
import com.alpha.kernel.application.profile.ProcessProfile;
import com.alpha.kernel.application.step.ApprovalStepHandler;
import com.alpha.kernel.domain.exception.KernelError;
import com.alpha.kernel.domain.model.*;
import com.alpha.kernel.domain.port.KernelPorts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 总部在途审批治理服务：
 * <p>默认情况下，在途审批实例在发起时固化目标机构序列以避免外部组织划转引发审计混乱；
 * 当发生并购/划转确需调整在途审批路径时，总部管理员可通过本服务显式触发路径重算与审计流水记录。
 */
@Service
public class ApprovalGovernanceService {

  private final KernelPorts.ApplyOrderRepository applyRepository;
  private final KernelPorts.ApprovalInstanceRepository approvalRepository;
  private final ProcessProfile.Repository profileRepository;
  private final ApprovalPathPlanner pathPlanner;
  private final KernelPorts.ApprovalUserQueryPort userQueryPort;
  private final DomainEventPublisher eventPublisher;

  public ApprovalGovernanceService(
      KernelPorts.ApplyOrderRepository applyRepository,
      KernelPorts.ApprovalInstanceRepository approvalRepository,
      ProcessProfile.Repository profileRepository,
      ApprovalPathPlanner pathPlanner,
      KernelPorts.ApprovalUserQueryPort userQueryPort,
      DomainEventPublisher eventPublisher) {
    this.applyRepository = applyRepository;
    this.approvalRepository = approvalRepository;
    this.profileRepository = profileRepository;
    this.pathPlanner = pathPlanner;
    this.userQueryPort = userQueryPort;
    this.eventPublisher = eventPublisher;
  }

  /**
   * 显式重算指定在途受理单的审批路径（保留已通过前缀节点，按最新外部机构层级重新生成待审节点）。
   */
  @Transactional(rollbackFor = Exception.class)
  public ApprovalPathPreviewService.ApprovalPathView rerouteInTransitApproval(
      String applyId, String hqOperatorId, String reason) {
    ApplyOrder order =
        applyRepository
            .findById(new KernelIds.ApplyId(applyId))
            .orElseThrow(() -> new BusinessException(KernelError.APPLY_NOT_FOUND));

    ApprovalInstance approval =
        approvalRepository
            .findPendingByApplyId(applyId)
            .orElseThrow(() -> new BusinessException(KernelError.APPROVAL_NOT_FOUND));

    ProcessProfile profile =
        profileRepository.resolve(
            order.bizType(),
            order.customerCode(),
            order.productCode(),
            order.planCode(),
            order.operationMode(),
            order.accountManagerCode());
    ProcessRule rule = profile.toDomainRule();

    List<ApprovalInstance.NodeSnapshot> recalculated =
        pathPlanner.planNodes(
            rule.approval(),
            order.customerCode(),
            order.productCode(),
            order.planCode(),
            approval.submitterId());

    int currentIdx = approval.currentNodeIndex();
    List<ApprovalInstance.NodeSnapshot> merged = new ArrayList<>();
    // 保留已经审批通过的历史节点，确保已签批审计链完整不变
    for (int i = 0; i < currentIdx && i < approval.nodes().size(); i++) {
      merged.add(approval.nodes().get(i));
    }
    int seq = merged.size() + 1;
    // 将最新规划的路径从当前游标处接续（若未越界则跳过已覆盖前缀，否则追加剩余节点）
    int startFrom = Math.min(currentIdx, Math.max(0, recalculated.size() - 1));
    for (int i = startFrom; i < recalculated.size(); i++) {
      ApprovalInstance.NodeSnapshot n = recalculated.get(i);
      merged.add(
          new ApprovalInstance.NodeSnapshot(
              seq++,
              n.nodeName(),
              n.targetScope(),
              n.planScope(),
              n.targetOrgIds(),
              n.targetPlanCodes(),
              n.channel(),
              n.roleCodes(),
              n.excludedUserIds(),
              n.signMode(),
              n.eligibleApprovers()));
    }

    int newCurrentIdx = Math.min(currentIdx, merged.size() - 1);
    approval.rerouteNodes(
        merged,
        newCurrentIdx,
        hqOperatorId,
        reason != null && !reason.isBlank() ? reason : "总部显式触发在途审批路径重算");
    approvalRepository.save(approval);
    eventPublisher.publishFrom(approval);

    if (order.status() == StepExecutionModels.OrderLifecycleStatus.WAITING_HUMAN
        && ApprovalStepHandler.STEP_CODE.equals(order.currentStepCode())) {
      ApprovalInstance.NodeSnapshot activeNode = approval.currentPendingNode();
      List<String> eligible =
          userQueryPort.listCurrentEligibleUserIds(activeNode.toEligibilityQuery());
      StepExecutionModels.HumanActionSpec action =
          new StepExecutionModels.HumanActionSpec(
              "APPROVE_OR_REJECT",
              "待业务审批（第 " + activeNode.nodeOrder() + " 级 - " + activeNode.nodeName() + "）",
              "在途审批路径已由总部重算更新，请有权审批人复核单据并提交审批意见",
              eligible,
              null,
              Map.of(
                  "approvalId", approval.id().value(),
                  "currentNodeOrder", activeNode.nodeOrder(),
                  "targetOrgIds", activeNode.targetOrgIds(),
                  "roleCodes", activeNode.roleCodes(),
                  "eligibleApprovers", eligible));
      order.suspendForHuman(action, Map.of("eligibleApprovers", eligible), hqOperatorId);
      applyRepository.save(order);
      eventPublisher.publishFrom(order);
    }

    return new ApprovalPathPreviewService(
        profileRepository, pathPlanner, approvalRepository, userQueryPort)
        .getRuntimePathView(applyId);
  }
}
