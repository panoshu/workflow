package com.alpha.kernel.application.profile;

import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.ProcessRule;

import java.util.List;
import java.util.Map;

/**
 * 六维差异化流程与审批策略配置（应用层配置模型）。
 */
public record ProcessProfile(
    String profileKey,
    String bizType,
    String customerCode,
    String productCode,
    String planCode,
    KernelEnums.OperationMode operationMode,
    String accountManagerCode,
    List<String> steps,
    String receiptTemplateCode,
    ApprovalConfig approval,
    Map<String, Object> uiSchema) {

  public ProcessRule toDomainRule() {
    ProcessRule.ApprovalRule approvalRule = null;
    if (approval != null) {
      List<ProcessRule.ApprovalNodeSpec> nodeSpecs =
          approval.nodes() == null
              ? List.of()
              : approval.nodes().stream()
              .map(
                  n ->
                      new ProcessRule.ApprovalNodeSpec(
                          n.nodeOrder(),
                          n.nodeName(),
                          n.targetScope(),
                          n.planScope(),
                          n.specificPlanCode(),
                          n.specificOrgId(),
                          n.ancestorOffset(),
                          n.targetLevel(),
                          n.roleScope(),
                          n.roleCodes(),
                          Boolean.TRUE.equals(n.excludeSubmitter()),
                          n.signMode(),
                          n.emptyPolicy()))
              .toList();
      approvalRule =
          new ProcessRule.ApprovalRule(approval.enabled(), nodeSpecs, approval.returnStepCode());
    }
    return new ProcessRule(steps, receiptTemplateCode, approvalRule);
  }

  public interface Repository {
    ProcessProfile resolve(
        String bizType,
        String customerCode,
        String productCode,
        String planCode,
        KernelEnums.OperationMode mode,
        String accountManagerCode);
  }

  public record ApprovalConfig(
      boolean enabled, List<ApprovalNodeRule> nodes, String returnStepCode) {

    public ApprovalConfig(boolean enabled, List<ApprovalNodeRule> nodes) {
      this(enabled, nodes, null);
    }
  }

  public record ApprovalNodeRule(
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
      Boolean excludeSubmitter,
      KernelEnums.ApprovalSignMode signMode,
      KernelEnums.EmptyApproverPolicy emptyPolicy) {

    /**
     * 兼容旧版 5 参数构造器
     */
    public ApprovalNodeRule(
        int nodeOrder,
        KernelEnums.PlanScopeType planScope,
        String specificPlanCode,
        KernelEnums.RoleScopeType roleScope,
        List<String> roleCodes) {
      this(
          nodeOrder,
          null,
          null,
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
  }
}
