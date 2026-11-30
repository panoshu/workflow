package com.alpha.kernel.domain.exception;

import com.alpha.core.exception.ErrorDefinition;

public enum KernelError implements ErrorDefinition {
  BIZ_CONFLICT_IN_TRANSIT("KERNEL_0001", "存在冲突的在途业务，暂无法办理"),
  APPLY_NOT_FOUND("KERNEL_0002", "业务申请单不存在"),
  BATCH_NOT_FOUND("KERNEL_0003", "业务批次不存在"),
  INVALID_STATE_TRANSITION("KERNEL_0004", "当前状态不允许执行该操作"),
  BLOCKER_VALIDATION_FAILED("KERNEL_0005", "存在阻断性业务校验不通过，请修正后重试"),
  APPROVAL_NOT_FOUND("KERNEL_0006", "审批流程实例不存在"),
  APPROVER_NOT_AUTHORIZED("KERNEL_0007", "当前用户无权审批该节点或违反同级互审回避规则"),
  NO_ELIGIBLE_APPROVER("KERNEL_0008", "未匹配到符合计划与角色范围的有权审批人"),
  EXTERNAL_CALL_FAILED("KERNEL_1001", "调用外部业务系统失败");

  private final String code;
  private final String message;

  KernelError(String code, String message) {
    this.code = code;
    this.message = message;
  }

  @Override
  public String code() {
    return code;
  }

  @Override
  public String message() {
    return message;
  }
}
