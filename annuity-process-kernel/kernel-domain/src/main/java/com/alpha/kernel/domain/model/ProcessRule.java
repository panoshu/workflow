package com.alpha.kernel.domain.model;

import java.util.List;

/**
 * 领域层流程与审批策略规则值对象（隔离应用层 YAML/DB 配置结构）。
 */
public record ProcessRule(
    List<String> steps,
    String receiptTemplateCode,
    ApprovalRule approval) {

  public boolean hasStep(String stepCode) {
    return steps != null && steps.contains(stepCode);
  }

  public boolean requiresApproval() {
    return approval != null
        && approval.enabled()
        && approval.nodes() != null
        && !approval.nodes().isEmpty();
  }

  public record ApprovalRule(
      boolean enabled,
      List<ApprovalNodeSpec> nodes,
      String returnStepCode) {

    public ApprovalRule(boolean enabled, List<ApprovalNodeSpec> nodes) {
      this(enabled, nodes, null);
    }
  }

  public record ApprovalNodeSpec(
      int nodeOrder,
      String nodeName,
      KernelEnums.TargetScopeType targetScope,
      KernelEnums.PlanScopeType planScope,
      String specificPlanCode,
      String specificOrgId,
      Integer ancestorOffset,
      Integer targetLevel,
      KernelEnums.RoleScopeType roleScope,
      List<String> roleCodes,
      boolean excludeSubmitter,
      KernelEnums.ApprovalSignMode signMode,
      KernelEnums.EmptyApproverPolicy emptyPolicy) {

    /**
     * 兼容旧版 5 参数构造器
     */
    public ApprovalNodeSpec(
        int nodeOrder,
        KernelEnums.PlanScopeType planScope,
        String specificPlanCode,
        KernelEnums.RoleScopeType roleScope,
        List<String> roleCodes) {
      this(
          nodeOrder,
          null,
          mapLegacyTargetScope(planScope),
          planScope,
          specificPlanCode,
          null,
          null,
          null,
          roleScope,
          roleCodes,
          roleScope == KernelEnums.RoleScopeType.SAME_ROLE_PEER,
          KernelEnums.ApprovalSignMode.ANY,
          KernelEnums.EmptyApproverPolicy.BLOCK_AND_ALERT);
    }

    private static KernelEnums.TargetScopeType mapLegacyTargetScope(KernelEnums.PlanScopeType ps) {
      if (ps == null) {
        return KernelEnums.TargetScopeType.CURRENT_ORG;
      }
      return switch (ps) {
        case CURRENT_PLAN -> KernelEnums.TargetScopeType.CURRENT_ORG;
        case PARENT_PLAN -> KernelEnums.TargetScopeType.ANCESTOR_LEVEL;
        case SPECIFIC_PLAN -> KernelEnums.TargetScopeType.SPECIFIC_ORG;
        case ALL_PLANS_OF_PRODUCT, ALL_PLANS_OF_CUSTOMER -> KernelEnums.TargetScopeType.HQ_APPROVAL;
      };
    }

    public KernelEnums.TargetScopeType effectiveTargetScope() {
      if (targetScope != null) {
        return targetScope;
      }
      return mapLegacyTargetScope(planScope);
    }

    public KernelEnums.ApprovalSignMode effectiveSignMode() {
      return signMode != null ? signMode : KernelEnums.ApprovalSignMode.ANY;
    }

    public KernelEnums.EmptyApproverPolicy effectiveEmptyPolicy() {
      return emptyPolicy != null ? emptyPolicy : KernelEnums.EmptyApproverPolicy.BLOCK_AND_ALERT;
    }

    public boolean effectiveExcludeSubmitter() {
      return excludeSubmitter || roleScope == KernelEnums.RoleScopeType.SAME_ROLE_PEER;
    }
  }
}
