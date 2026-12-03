package com.alpha.kernel.application.approval;

import com.alpha.kernel.domain.model.ApprovalInstance;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.ProcessRule;
import com.alpha.kernel.domain.port.KernelPorts;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 同级平行机构审批节点解析器：
 * <p>默认查询同一直接父机构下的平行兄弟机构（排除本机构自身），多同级机构时默认采用“或签（ANY，任一兄弟机构过审即通过）”。
 */
@Component
public class SiblingOrgNodeResolver implements ApprovalNodeResolver {

  private final KernelPorts.OrgHierarchyPort orgHierarchyPort;

  public SiblingOrgNodeResolver(KernelPorts.OrgHierarchyPort orgHierarchyPort) {
    this.orgHierarchyPort = orgHierarchyPort;
  }

  @Override
  public boolean supports(KernelEnums.TargetScopeType scopeType) {
    return scopeType == KernelEnums.TargetScopeType.SIBLING_ORG;
  }

  @Override
  public List<ApprovalInstance.NodeSnapshot> resolve(ResolveRequest req) {
    ProcessRule.ApprovalNodeSpec spec = req.spec();
    List<KernelPorts.OrgHierarchyPort.OrgNode> siblings =
        orgHierarchyPort.listDirectSiblings(req.customerCode());
    if (siblings.isEmpty()) {
      return List.of();
    }
    List<String> siblingOrgIds = siblings.stream().map(KernelPorts.OrgHierarchyPort.OrgNode::orgId).toList();
    List<String> siblingPlans = new ArrayList<>();
    for (KernelPorts.OrgHierarchyPort.OrgNode s : siblings) {
      if (s.boundPlanCodes() != null) {
        siblingPlans.addAll(s.boundPlanCodes());
      }
    }
    List<String> excluded =
        spec.effectiveExcludeSubmitter() && req.submitterId() != null
            ? List.of(req.submitterId())
            : List.of();
    String name =
        spec.nodeName() != null && !spec.nodeName().isBlank()
            ? spec.nodeName()
            : "同级平行机构复核（或签）";
    return List.of(
        new ApprovalInstance.NodeSnapshot(
            spec.nodeOrder(),
            name,
            KernelEnums.TargetScopeType.SIBLING_ORG,
            spec.planScope(),
            siblingOrgIds,
            List.copyOf(siblingPlans),
            "EXTERNAL",
            spec.roleCodes() == null ? List.of() : List.copyOf(spec.roleCodes()),
            excluded,
            spec.effectiveSignMode(),
            List.of()));
  }
}
