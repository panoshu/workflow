package com.alpha.kernel.application.approval;

import com.alpha.kernel.domain.model.ApprovalInstance;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.ProcessRule;
import com.alpha.kernel.domain.port.KernelPorts;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 总部审批节点解析器（HQ 渠道）。
 */
@Component
public class HqApprovalNodeResolver implements ApprovalNodeResolver {

  private final KernelPorts.OrgHierarchyPort orgHierarchyPort;

  public HqApprovalNodeResolver(KernelPorts.OrgHierarchyPort orgHierarchyPort) {
    this.orgHierarchyPort = orgHierarchyPort;
  }

  @Override
  public boolean supports(KernelEnums.TargetScopeType scopeType) {
    return scopeType == KernelEnums.TargetScopeType.HQ_APPROVAL;
  }

  @Override
  public List<ApprovalInstance.NodeSnapshot> resolve(ResolveRequest req) {
    ProcessRule.ApprovalNodeSpec spec = req.spec();
    String hqOrgId =
        orgHierarchyPort.findHqOrg().map(KernelPorts.OrgHierarchyPort.OrgNode::orgId).orElse("ORG-HQ");
    List<String> excluded =
        spec.effectiveExcludeSubmitter() && req.submitterId() != null
            ? List.of(req.submitterId())
            : List.of();
    String nodeName =
        spec.nodeName() != null && !spec.nodeName().isBlank() ? spec.nodeName() : "总部终审";

    return List.of(
        new ApprovalInstance.NodeSnapshot(
            spec.nodeOrder(),
            nodeName,
            KernelEnums.TargetScopeType.HQ_APPROVAL,
            spec.planScope(),
            List.of(hqOrgId),
            List.of(),
            "HQ",
            spec.roleCodes() == null ? List.of() : List.copyOf(spec.roleCodes()),
            excluded,
            spec.effectiveSignMode(),
            List.of()));
  }
}
