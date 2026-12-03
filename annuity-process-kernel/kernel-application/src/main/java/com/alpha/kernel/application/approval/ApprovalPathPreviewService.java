package com.alpha.kernel.application.approval;

import com.alpha.kernel.application.profile.ProcessProfile;
import com.alpha.kernel.domain.model.ApprovalInstance;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.ProcessRule;
import com.alpha.kernel.domain.port.KernelPorts;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 审批路径预览与运行时进度查询服务：
 * <ul>
 *   <li>发起前预览：复用 {@link ApprovalPathPlanner}，在不落库的前提下计算完整审批路径及实时候选审批人；</li>
 *   <li>运行态进度：结合 {@link ApprovalInstance} 固化路径与实时权限目录，展示每级节点状态（PASSED/IN_PROGRESS/WAITING/REJECTED/RETURNED）及当前所在节点。</li>
 * </ul>
 */
@Service
public class ApprovalPathPreviewService {

  private final ProcessProfile.Repository profileRepository;
  private final ApprovalPathPlanner pathPlanner;
  private final KernelPorts.ApprovalInstanceRepository approvalRepository;
  private final KernelPorts.ApprovalUserQueryPort userQueryPort;

  public ApprovalPathPreviewService(
      ProcessProfile.Repository profileRepository,
      ApprovalPathPlanner pathPlanner,
      KernelPorts.ApprovalInstanceRepository approvalRepository,
      KernelPorts.ApprovalUserQueryPort userQueryPort) {
    this.profileRepository = profileRepository;
    this.pathPlanner = pathPlanner;
    this.approvalRepository = approvalRepository;
    this.userQueryPort = userQueryPort;
  }

  public ApprovalPathView previewBeforeSubmit(PreviewRequest req) {
    ProcessProfile profile =
        profileRepository.resolve(
            req.bizType(),
            req.customerCode(),
            req.productCode(),
            req.planCode(),
            req.operationMode(),
            req.accountManagerCode());
    ProcessRule rule = profile.toDomainRule();
    if (!rule.requiresApproval()) {
      return new ApprovalPathView(null, "NOT_REQUIRED", -1, List.of());
    }
    List<ApprovalInstance.NodeSnapshot> planned =
        pathPlanner.planNodes(
            rule.approval(),
            req.customerCode(),
            req.productCode(),
            req.planCode(),
            req.submitterId());
    List<NodeProgressView> views =
        planned.stream()
            .map(
                n ->
                    new NodeProgressView(
                        n.nodeOrder(),
                        n.nodeName(),
                        n.effectiveScopeLabel(),
                        n.targetOrgIds(),
                        n.channel(),
                        n.roleCodes(),
                        n.signMode() != null ? n.signMode().name() : "ANY",
                        "WAITING",
                        userQueryPort.listCurrentEligibleUserIds(n.toEligibilityQuery()),
                        null,
                        null,
                        null,
                        null))
            .toList();
    return new ApprovalPathView(null, "PREVIEW", 0, views);
  }

  public ApprovalPathView getRuntimePathView(String applyId) {
    List<ApprovalInstance> instances = approvalRepository.findAllByApplyId(applyId);
    if (instances.isEmpty()) {
      return new ApprovalPathView(null, "NO_APPROVAL_INSTANCE", -1, List.of());
    }
    ApprovalInstance latest = instances.getLast();

    Map<Integer, ApprovalInstance.ApprovalAction> actionByNodeOrder = new HashMap<>();
    for (ApprovalInstance.ApprovalAction action : latest.actions()) {
      if (action.nodeOrder() > 0) {
        actionByNodeOrder.put(action.nodeOrder(), action);
      }
    }

    List<NodeProgressView> views = new ArrayList<>();
    List<ApprovalInstance.NodeSnapshot> nodes = latest.nodes();
    for (int i = 0; i < nodes.size(); i++) {
      ApprovalInstance.NodeSnapshot node = nodes.get(i);
      ApprovalInstance.ApprovalAction action = actionByNodeOrder.get(node.nodeOrder());
      String nodeStatus = resolveNodeStatus(latest.status(), latest.currentNodeIndex(), i, action);
      List<String> eligible =
          ("IN_PROGRESS".equals(nodeStatus) || "WAITING".equals(nodeStatus))
              ? userQueryPort.listCurrentEligibleUserIds(node.toEligibilityQuery())
              : List.of();
      views.add(
          new NodeProgressView(
              node.nodeOrder(),
              node.nodeName(),
              node.effectiveScopeLabel(),
              node.targetOrgIds(),
              node.channel(),
              node.roleCodes(),
              node.signMode() != null ? node.signMode().name() : "ANY",
              nodeStatus,
              eligible,
              action != null ? action.approverId() : null,
              action != null ? action.decision() : null,
              action != null ? action.comment() : null,
              action != null ? action.actedAt() : null));
    }

    return new ApprovalPathView(
        latest.id().value(), latest.status().name(), latest.currentNodeIndex(), views);
  }

  private String resolveNodeStatus(
      KernelEnums.ApprovalStatus instStatus,
      int currentIdx,
      int idx,
      ApprovalInstance.ApprovalAction action) {
    if (action != null) {
      return switch (action.decision()) {
        case "APPROVE" -> "PASSED";
        case "REJECT" -> "REJECTED";
        case "RETURN_TO_APPLICANT" -> "RETURNED";
        default -> action.decision();
      };
    }
    if (instStatus == KernelEnums.ApprovalStatus.PENDING) {
      if (idx < currentIdx) {
        return "PASSED";
      }
      if (idx == currentIdx) {
        return "IN_PROGRESS";
      }
      return "WAITING";
    }
    return instStatus.name();
  }

  public record PreviewRequest(
      String bizType,
      String customerCode,
      String productCode,
      String planCode,
      KernelEnums.OperationMode operationMode,
      String accountManagerCode,
      String submitterId) {
  }

  public record ApprovalPathView(
      String approvalId,
      String status,
      int currentNodeIndex,
      List<NodeProgressView> nodes) {
  }

  public record NodeProgressView(
      int nodeOrder,
      String nodeName,
      String targetScope,
      List<String> targetOrgIds,
      String channel,
      List<String> roleCodes,
      String signMode,
      String status,
      List<String> currentEligibleUsers,
      String actedBy,
      String decision,
      String comment,
      Instant actedAt) {
  }
}
