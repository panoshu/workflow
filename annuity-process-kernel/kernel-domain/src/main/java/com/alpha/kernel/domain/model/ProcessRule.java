package com.alpha.kernel.domain.model;

import java.util.List;

/**
 * 领域层流程与审批策略规则值对象（隔离应用层 YAML 配置结构）。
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

  public record ApprovalRule(boolean enabled, List<ApprovalNodeSpec> nodes) {}

  public record ApprovalNodeSpec(
      int nodeOrder,
      KernelEnums.PlanScopeType planScope,
      String specificPlanCode,
      KernelEnums.RoleScopeType roleScope,
      List<String> roleCodes) {}
}
