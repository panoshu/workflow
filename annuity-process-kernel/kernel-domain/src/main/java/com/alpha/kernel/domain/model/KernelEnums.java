package com.alpha.kernel.domain.model;

public final class KernelEnums {
  private KernelEnums() {
  }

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
    /**
     * 审批退回申请人修改后重提
     */
    RETURNED,
    /**
     * 因申请人主动退回修改上一步而作废
     */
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

  /**
   * 审批节点机构/范围定位策略枚举（支持通过 ApprovalNodeResolver SPI 扩展新类型，无需修改引擎核心）。
   */
  public enum TargetScopeType {
    /**
     * 同计划/同机构审批（支持同角色互审 excludeSubmitter=true 或管理角色审批）
     */
    CURRENT_ORG,
    /**
     * 同级平行机构审批（同一直接父机构下的兄弟机构，排除本机构，默认走或签 ANY）
     */
    SIBLING_ORG,
    /**
     * 上级机构逐级向上审批（从直接父机构逐级向上展开多个节点）
     */
    ANCESTOR_UPWARD,
    /**
     * 上级指定层级机构审批（按相对偏移 ancestorOffset 或绝对层级 targetLevel 定位）
     */
    ANCESTOR_LEVEL,
    /**
     * 指定机构或指定计划审批
     */
    SPECIFIC_ORG,
    /**
     * 总部审批（HQ 渠道）
     */
    HQ_APPROVAL
  }

  /**
   * 节点内多机构/多人会签或或签模式。
   */
  public enum ApprovalSignMode {
    /**
     * 或签：任一命中机构/有权人审批通过即进入下一节点（同级兄弟机构默认模式）
     */
    ANY,
    /**
     * 会签：预留扩展枚举（需全部命中主体确认）
     */
    ALL
  }

  /**
   * 节点解析不到有效审批人时的兜底策略。
   */
  public enum EmptyApproverPolicy {
    /**
     * 严格阻断并告警，不允许绕过审批
     */
    BLOCK_AND_ALERT,
    /**
     * 自动升级至直接上级机构
     */
    ESCALATE_TO_PARENT,
    /**
     * 自动兜底转交总部审批
     */
    FALLBACK_TO_HQ
  }

  /**
   * 审批驳回处理模式（同时支持终止单据与退回申请人修改重提）。
   */
  public enum RejectAction {
    /**
     * 终止单据（ApplyOrder 置为 REJECTED 终态）
     */
    REJECT_TERMINATE,
    /**
     * 退回申请人指定步骤（如材料/确认步骤），修改后可重新提交
     */
    RETURN_TO_APPLICANT
  }
}
