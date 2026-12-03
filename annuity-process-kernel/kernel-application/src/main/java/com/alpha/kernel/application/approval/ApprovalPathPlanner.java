package com.alpha.kernel.application.approval;

import com.alpha.core.exception.BusinessException;
import com.alpha.kernel.domain.exception.KernelError;
import com.alpha.kernel.domain.model.ApprovalInstance;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.ProcessRule;
import com.alpha.kernel.domain.port.KernelPorts;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 审批路径规划器：
 * <p>通过 {@link ApprovalNodeResolver} SPI 链将配置的审批策略展开为固化的目标机构节点序列（targetOrgIds + 角色资格规则），
 * 并应用空审批人兜底策略（阻断告警 / 升级上级 / 兜底总部）。
 */
@Service
public class ApprovalPathPlanner {

  private final List<ApprovalNodeResolver> resolvers;
  private final KernelPorts.OrgHierarchyPort orgHierarchyPort;
  private final KernelPorts.ApprovalUserQueryPort userQueryPort;

  public ApprovalPathPlanner(
      List<ApprovalNodeResolver> resolvers,
      KernelPorts.OrgHierarchyPort orgHierarchyPort,
      KernelPorts.ApprovalUserQueryPort userQueryPort) {
    this.resolvers = resolvers;
    this.orgHierarchyPort = orgHierarchyPort;
    this.userQueryPort = userQueryPort;
  }

  public List<ApprovalInstance.NodeSnapshot> planNodes(
      ProcessRule.ApprovalRule approvalRule,
      String customerCode,
      String productCode,
      String planCode,
      String submitterId) {
    if (approvalRule == null || !approvalRule.enabled() || approvalRule.nodes() == null) {
      return List.of();
    }

    List<ApprovalInstance.NodeSnapshot> planned = new ArrayList<>();
    int seq = 1;

    for (ProcessRule.ApprovalNodeSpec spec : approvalRule.nodes()) {
      KernelEnums.TargetScopeType scopeType = spec.effectiveTargetScope();
      ApprovalNodeResolver resolver =
          resolvers.stream()
              .filter(r -> r.supports(scopeType))
              .findFirst()
              .orElseThrow(
                  () ->
                      new IllegalStateException(
                          "未找到支持的审批节点解析器 ApprovalNodeResolver: " + scopeType));

      List<ApprovalInstance.NodeSnapshot> resolved =
          resolver.resolve(
              new ApprovalNodeResolver.ResolveRequest(
                  spec, customerCode, productCode, planCode, submitterId));

      if (resolved.isEmpty()) {
        resolved = applyEmptyFallback(spec, customerCode, submitterId, "未定位到目标审批机构");
      }

      for (ApprovalInstance.NodeSnapshot node : resolved) {
        List<String> currentCandidates =
            userQueryPort.listCurrentEligibleUserIds(node.toEligibilityQuery());
        ApprovalInstance.NodeSnapshot effectiveNode = node;
        if (currentCandidates.isEmpty()) {
          List<ApprovalInstance.NodeSnapshot> fallbackNodes =
              applyEmptyFallback(spec, customerCode, submitterId, "目标机构下无可用审批人");
          effectiveNode = fallbackNodes.getFirst();
          currentCandidates =
              userQueryPort.listCurrentEligibleUserIds(effectiveNode.toEligibilityQuery());
          if (currentCandidates.isEmpty()) {
            throw new BusinessException(KernelError.NO_ELIGIBLE_APPROVER)
                .withUserDetail("节点[" + effectiveNode.nodeName() + "]兜底后仍无可用审批人");
          }
        }
        planned.add(
            new ApprovalInstance.NodeSnapshot(
                seq++,
                effectiveNode.nodeName(),
                effectiveNode.targetScope(),
                effectiveNode.planScope(),
                effectiveNode.targetOrgIds(),
                effectiveNode.targetPlanCodes(),
                effectiveNode.channel(),
                effectiveNode.roleCodes(),
                effectiveNode.excludedUserIds(),
                effectiveNode.signMode(),
                currentCandidates));
      }
    }
    return planned;
  }

  private List<ApprovalInstance.NodeSnapshot> applyEmptyFallback(
      ProcessRule.ApprovalNodeSpec spec,
      String customerCode,
      String submitterId,
      String reason) {
    KernelEnums.EmptyApproverPolicy policy = spec.effectiveEmptyPolicy();
    List<String> excluded =
        spec.effectiveExcludeSubmitter() && submitterId != null
            ? List.of(submitterId)
            : List.of();
    return switch (policy) {
      case BLOCK_AND_ALERT -> throw new BusinessException(KernelError.NO_ELIGIBLE_APPROVER)
          .withUserDetail("节点" + spec.nodeOrder() + "(" + spec.effectiveTargetScope() + "): " + reason);
      case ESCALATE_TO_PARENT -> {
        List<KernelPorts.OrgHierarchyPort.OrgNode> ancestors =
            orgHierarchyPort.listAncestors(customerCode);
        if (ancestors.isEmpty()) {
          throw new BusinessException(KernelError.NO_ELIGIBLE_APPROVER)
              .withUserDetail("节点" + spec.nodeOrder() + "尝试升级上级机构失败，无上级机构");
        }
        KernelPorts.OrgHierarchyPort.OrgNode parent = ancestors.getFirst();
        yield List.of(
            new ApprovalInstance.NodeSnapshot(
                spec.nodeOrder(),
                (spec.nodeName() != null ? spec.nodeName() : "审批节点") + "(升级至" + parent.orgName() + ")",
                KernelEnums.TargetScopeType.ANCESTOR_LEVEL,
                spec.planScope(),
                List.of(parent.orgId()),
                parent.boundPlanCodes() == null ? List.of() : parent.boundPlanCodes(),
                parent.hq() ? "HQ" : "EXTERNAL",
                spec.roleCodes() == null ? List.of() : spec.roleCodes(),
                excluded,
                spec.effectiveSignMode(),
                List.of()));
      }
      case FALLBACK_TO_HQ -> {
        Optional<KernelPorts.OrgHierarchyPort.OrgNode> hq = orgHierarchyPort.findHqOrg();
        String hqId = hq.map(KernelPorts.OrgHierarchyPort.OrgNode::orgId).orElse("ORG-HQ");
        yield List.of(
            new ApprovalInstance.NodeSnapshot(
                spec.nodeOrder(),
                (spec.nodeName() != null ? spec.nodeName() : "审批节点") + "(兜底转总部)",
                KernelEnums.TargetScopeType.HQ_APPROVAL,
                spec.planScope(),
                List.of(hqId),
                List.of(),
                "HQ",
                spec.roleCodes() == null ? List.of() : spec.roleCodes(),
                excluded,
                spec.effectiveSignMode(),
                List.of()));
      }
    };
  }
}
