package com.alpha.kernel.application.approval;

import com.alpha.kernel.domain.model.ApprovalInstance;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.ProcessRule;
import com.alpha.kernel.domain.port.KernelPorts;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 上级机构逐级向上审批节点解析器：
 * <p>从当前客户的直接父机构开始，逐级向上展开为多个顺序人工确认节点（每级均需人工确认，不跳过）。
 * 若配置了 {@code ancestorOffset}（>0），则限制最多向上追溯的级数。
 */
@Component
public class AncestorUpwardNodeResolver implements ApprovalNodeResolver {

  private final KernelPorts.OrgHierarchyPort orgHierarchyPort;

  public AncestorUpwardNodeResolver(KernelPorts.OrgHierarchyPort orgHierarchyPort) {
    this.orgHierarchyPort = orgHierarchyPort;
  }

  @Override
  public boolean supports(KernelEnums.TargetScopeType scopeType) {
    return scopeType == KernelEnums.TargetScopeType.ANCESTOR_UPWARD;
  }

  @Override
  public List<ApprovalInstance.NodeSnapshot> resolve(ResolveRequest req) {
    ProcessRule.ApprovalNodeSpec spec = req.spec();
    List<KernelPorts.OrgHierarchyPort.OrgNode> ancestors =
        orgHierarchyPort.listAncestors(req.customerCode());
    if (ancestors.isEmpty()) {
      return List.of();
    }
    int limit =
        spec.ancestorOffset() != null && spec.ancestorOffset() > 0
            ? Math.min(spec.ancestorOffset(), ancestors.size())
            : ancestors.size();

    List<String> excluded =
        spec.effectiveExcludeSubmitter() && req.submitterId() != null
            ? List.of(req.submitterId())
            : List.of();

    List<ApprovalInstance.NodeSnapshot> result = new ArrayList<>();
    for (int i = 0; i < limit; i++) {
      KernelPorts.OrgHierarchyPort.OrgNode ancestor = ancestors.get(i);
      String channel = ancestor.hq() ? "HQ" : "EXTERNAL";
      String baseName =
          spec.nodeName() != null && !spec.nodeName().isBlank() ? spec.nodeName() : "上级逐级审批";
      String nodeName = baseName + " - " + ancestor.orgName();
      result.add(
          new ApprovalInstance.NodeSnapshot(
              spec.nodeOrder(),
              nodeName,
              KernelEnums.TargetScopeType.ANCESTOR_UPWARD,
              spec.planScope(),
              List.of(ancestor.orgId()),
              ancestor.boundPlanCodes() == null ? List.of() : List.copyOf(ancestor.boundPlanCodes()),
              channel,
              spec.roleCodes() == null ? List.of() : List.copyOf(spec.roleCodes()),
              excluded,
              spec.effectiveSignMode(),
              List.of()));
    }
    return result;
  }
}
