package com.alpha.kernel.domain.model;

public final class KernelEnums {
  private KernelEnums() {}

  public enum ProductType {
    SINGLE,
    COLLECTIVE
  }

  public enum OperationMode {
    SINGLE_TRUSTEE,
    TRUSTEE_AND_ACCOUNT_MANAGER
  }

  public enum BatchStatus {
    ACTIVE,
    COMPLETED,
    PARTIALLY_COMPLETED,
    CANCELLED
  }

  public enum TransitionDirection {
    NEXT,
    PREV
  }

  public enum ApprovalStatus {
    PENDING,
    APPROVED,
    REJECTED,
    /** 因申请人主动退回修改上一步而作废 */
    CANCELLED
  }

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
