package com.alpha.kernel.application.approval;

import com.alpha.kernel.domain.model.ApprovalInstance;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.ProcessRule;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 指定机构/指定计划审批节点解析器。
 */
@Component
public class SpecificOrgNodeResolver implements ApprovalNodeResolver {

  @Override
  public boolean supports(KernelEnums.TargetScopeType scopeType) {
    return scopeType == KernelEnums.TargetScopeType.SPECIFIC_ORG;
  }

  @Override
  public List<ApprovalInstance.NodeSnapshot> resolve(ResolveRequest req) {
    ProcessRule.ApprovalNodeSpec spec = req.spec();
    List<String> orgIds =
        spec.specificOrgId() != null && !spec.specificOrgId().isBlank()
            ? List.of(spec.specificOrgId())
            : List.of();
    List<String> planCodes =
        spec.specificPlanCode() != null && !spec.specificPlanCode().isBlank()
            ? List.of(spec.specificPlanCode())
            : List.of();
    List<String> excluded =
        spec.effectiveExcludeSubmitter() && req.submitterId() != null
            ? List.of(req.submitterId())
            : List.of();
    String nodeName =
        spec.nodeName() != null && !spec.nodeName().isBlank() ? spec.nodeName() : "指定机构/计划审批";

    return List.of(
        new ApprovalInstance.NodeSnapshot(
            spec.nodeOrder(),
            nodeName,
            KernelEnums.TargetScopeType.SPECIFIC_ORG,
            spec.planScope(),
            orgIds,
            planCodes,
            "EXTERNAL",
            spec.roleCodes() == null ? List.of() : List.copyOf(spec.roleCodes()),
            excluded,
            spec.effectiveSignMode(),
            List.of()));
  }
}
