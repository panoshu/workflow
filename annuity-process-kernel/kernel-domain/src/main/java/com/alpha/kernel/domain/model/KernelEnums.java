package com.alpha.kernel.domain.model;

public final class KernelEnums {
  private KernelEnums() {
  }

  public enum ProductType {SINGLE, COLLECTIVE}

  public enum OperationMode {SINGLE_TRUSTEE, TRUSTEE_AND_ACCOUNT_MANAGER}

  public enum ApplyStatus {
    DRAFT,
    FORM_PARSE_FAILED,
    LOCAL_VALIDATED,
    BLOCKED_FIX_REQUIRED,
    EXTERNAL_VALIDATED,
    CONFIRM_REQUIRED,
    MATERIALS_PENDING,
    READY_TO_SUBMIT,
    PENDING_APPROVAL,
    APPROVED,
    REJECTED,
    ACCEPTED,
    ARCHIVING,
    COMPLETED;

    public boolean isInTransit() {
      return this == ACCEPTED || this == ARCHIVING;
    }
  }

  /**
   * 面向前端的“当前人工介入动作”指引枚举。
   */
  public enum HumanActionType {
    UPLOAD_OR_INPUT_DATA,
    DOWNLOAD_AND_FIX_FORM_ERRORS,
    FIX_BLOCKER_ISSUES,
    CONFIRM_WARNINGS,
    UPLOAD_MATERIALS,
    PREVIEW_AND_SUBMIT,
    APPROVE_OR_REJECT,
    NONE_IN_TRANSIT,
    NONE_FINISHED
  }

  public enum TransitionDirection {NEXT, PREV}

  public enum ApprovalStatus {PENDING, APPROVED, REJECTED}

  public enum PlanScopeType {
    CURRENT_PLAN,
    PARENT_PLAN,
    SPECIFIC_PLAN,
    ALL_PLANS_OF_PRODUCT,
    ALL_PLANS_OF_CUSTOMER
  }

  public enum RoleScopeType {
    SAME_ROLE_PEER,
    HIGHER_ROLE,
    SPECIFIED_ROLE
  }
}
