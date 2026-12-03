package com.alpha.kernel.application.approval;

import com.alpha.kernel.domain.model.ApprovalInstance;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.ProcessRule;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 同机构/同计划审批节点解析器（支持同角色互审 excludeSubmitter=true 或本机构管理角色审批）。
 */
@Component
public class CurrentOrgNodeResolver implements ApprovalNodeResolver {

  @Override
  public boolean supports(KernelEnums.TargetScopeType scopeType) {
    return scopeType == KernelEnums.TargetScopeType.CURRENT_ORG;
  }

  @Override
  public List<ApprovalInstance.NodeSnapshot> resolve(ResolveRequest req) {
    ProcessRule.ApprovalNodeSpec spec = req.spec();
    List<String> excluded =
        spec.effectiveExcludeSubmitter() && req.submitterId() != null
            ? List.of(req.submitterId())
            : List.of();
    String defaultName =
        spec.effectiveExcludeSubmitter() ? "本机构同角色互审" : "本机构管理角色审批";
    return List.of(
        new ApprovalInstance.NodeSnapshot(
            spec.nodeOrder(),
            spec.nodeName() != null && !spec.nodeName().isBlank() ? spec.nodeName() : defaultName,
            KernelEnums.TargetScopeType.CURRENT_ORG,
            spec.planScope(),
            req.customerCode() == null ? List.of() : List.of(req.customerCode()),
            req.planCode() == null ? List.of() : List.of(req.planCode()),
            "EXTERNAL",
            spec.roleCodes() == null ? List.of() : List.copyOf(spec.roleCodes()),
            excluded,
            spec.effectiveSignMode(),
            List.of()));
  }
}
