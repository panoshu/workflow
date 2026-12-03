package com.alpha.kernel.application.approval;

import com.alpha.kernel.domain.model.ApprovalInstance;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.ProcessRule;
import com.alpha.kernel.domain.port.KernelPorts;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 上级指定层级机构审批节点解析器：
 * <ul>
 *   <li>若配置 {@code targetLevel}（绝对层级，如 2=一级集团），精确命中该层级的祖先机构；</li>
 *   <li>否则按 {@code ancestorOffset}（相对层级偏移，默认 1=直接父机构，2=祖父机构）定位唯一上级机构。</li>
 * </ul>
 */
@Component
public class AncestorLevelNodeResolver implements ApprovalNodeResolver {

  private final KernelPorts.OrgHierarchyPort orgHierarchyPort;

  public AncestorLevelNodeResolver(KernelPorts.OrgHierarchyPort orgHierarchyPort) {
    this.orgHierarchyPort = orgHierarchyPort;
  }

  @Override
  public boolean supports(KernelEnums.TargetScopeType scopeType) {
    return scopeType == KernelEnums.TargetScopeType.ANCESTOR_LEVEL;
  }

  @Override
  public List<ApprovalInstance.NodeSnapshot> resolve(ResolveRequest req) {
    ProcessRule.ApprovalNodeSpec spec = req.spec();
    List<KernelPorts.OrgHierarchyPort.OrgNode> ancestors =
        orgHierarchyPort.listAncestors(req.customerCode());
    if (ancestors.isEmpty()) {
      return List.of();
    }

    KernelPorts.OrgHierarchyPort.OrgNode target = null;
    if (spec.targetLevel() != null && spec.targetLevel() > 0) {
      target =
          ancestors.stream()
              .filter(a -> a.level() == spec.targetLevel())
              .findFirst()
              .orElse(null);
    } else {
      int offset =
          spec.ancestorOffset() != null && spec.ancestorOffset() > 0 ? spec.ancestorOffset() : 1;
      if (offset <= ancestors.size()) {
        target = ancestors.get(offset - 1);
      }
    }

    if (target == null) {
      return List.of();
    }

    List<String> excluded =
        spec.effectiveExcludeSubmitter() && req.submitterId() != null
            ? List.of(req.submitterId())
            : List.of();
    String channel = target.hq() ? "HQ" : "EXTERNAL";
    String nodeName =
        spec.nodeName() != null && !spec.nodeName().isBlank()
            ? spec.nodeName()
            : "上级指定层级审批 - " + target.orgName();

    return List.of(
        new ApprovalInstance.NodeSnapshot(
            spec.nodeOrder(),
            nodeName,
            KernelEnums.TargetScopeType.ANCESTOR_LEVEL,
            spec.planScope(),
            List.of(target.orgId()),
            target.boundPlanCodes() == null ? List.of() : List.copyOf(target.boundPlanCodes()),
            channel,
            spec.roleCodes() == null ? List.of() : List.copyOf(spec.roleCodes()),
            excluded,
            spec.effectiveSignMode(),
            List.of()));
  }
}
