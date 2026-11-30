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
                          n.planScope(),
                          n.specificPlanCode(),
                          n.roleScope(),
                          n.roleCodes()))
              .toList();
      approvalRule = new ProcessRule.ApprovalRule(approval.enabled(), nodeSpecs);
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

  public record ApprovalConfig(boolean enabled, List<ApprovalNodeRule> nodes) {}

  public record ApprovalNodeRule(
      int nodeOrder,
      KernelEnums.PlanScopeType planScope,
      String specificPlanCode,
      KernelEnums.RoleScopeType roleScope,
      List<String> roleCodes) {}
}
