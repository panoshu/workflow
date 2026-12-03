package com.alpha.kernel.domain.model;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.core.exception.DomainException;
import com.alpha.kernel.domain.event.KernelEvents;
import com.alpha.kernel.domain.exception.KernelError;
import com.alpha.kernel.domain.port.KernelPorts;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 审批流实例聚合根：
 * <ul>
 *   <li>节点中固化“目标机构 ID 序列（targetOrgIds）+ 渠道 + 角色列表 + 排除人员（submitterId）”，
 *       避免外部组织划转导致在途单据路由突变，同时不静态写死具体人员 ID，确保人员入离职/调岗后实时生效；</li>
 *   <li>支持多级审批每级人工确认（不自动跳过跨级同一人）；</li>
 *   <li>支持审批驳回终止（REJECTED）、退回申请人修改重提（RETURNED）以及总部显式路径重算（REROUTE）。</li>
 * </ul>
 */
public class ApprovalInstance extends AggregateRoot<KernelIds.ApprovalId> {

  private final String applyId;
  private final String submitterId;
  private final List<ApprovalAction> actions;
  private final Instant createdAt;
  private List<NodeSnapshot> nodes;
  private int currentNodeIndex;
  private KernelEnums.ApprovalStatus status;

  private ApprovalInstance(
      KernelIds.ApprovalId id,
      String applyId,
      String submitterId,
      List<NodeSnapshot> nodes,
      int currentNodeIndex,
      KernelEnums.ApprovalStatus status,
      List<ApprovalAction> actions,
      Instant createdAt) {
    super(id);
    this.applyId = applyId;
    this.submitterId = submitterId;
    this.nodes = List.copyOf(nodes);
    this.currentNodeIndex = currentNodeIndex;
    this.status = status;
    this.actions = new ArrayList<>(actions == null ? List.of() : actions);
    this.createdAt = createdAt;
  }

  public static ApprovalInstance start(
      KernelIds.ApprovalId id, String applyId, String submitterId, List<NodeSnapshot> nodes) {
    if (nodes == null || nodes.isEmpty()) {
      throw new DomainException(KernelError.NO_ELIGIBLE_APPROVER);
    }
    Instant now = Instant.now();
    ApprovalInstance inst =
        new ApprovalInstance(
            id, applyId, submitterId, nodes, 0, KernelEnums.ApprovalStatus.PENDING, List.of(), now);
    NodeSnapshot first = nodes.getFirst();
    inst.registerEvent(
        new KernelEvents.ApprovalStartedEvent(
            id.value(),
            now,
            applyId,
            first.nodeOrder(),
            first.effectiveScopeLabel(),
            first.roleCodes(),
            first.eligibleApprovers()));
    return inst;
  }

  public static ApprovalInstance reconstitute(
      KernelIds.ApprovalId id,
      String applyId,
      String submitterId,
      List<NodeSnapshot> nodes,
      int currentNodeIndex,
      KernelEnums.ApprovalStatus status,
      List<ApprovalAction> actions,
      Instant createdAt) {
    return new ApprovalInstance(
        id, applyId, submitterId, nodes, currentNodeIndex, status, actions, createdAt);
  }

  /**
   * 兼容旧版静态审批人鉴权的通过方法。
   */
  public boolean approve(String approverId, String comment) {
    NodeSnapshot node = currentPendingNode();
    boolean authorized =
        node.eligibleApprovers() != null && node.eligibleApprovers().contains(approverId);
    return approve(approverId, comment, authorized);
  }

  /**
   * 基于动态权限目录鉴权的审批通过方法：每级均需人工显式点击确认，仅推进 1 个节点。
   */
  public boolean approve(String approverId, String comment, boolean authorized) {
    NodeSnapshot node = requirePendingAndAuthorized(authorized);
    actions.add(new ApprovalAction(node.nodeOrder(), approverId, "APPROVE", comment, Instant.now()));
    boolean completed = (currentNodeIndex + 1 >= nodes.size());
    if (completed) {
      this.status = KernelEnums.ApprovalStatus.APPROVED;
    } else {
      this.currentNodeIndex++;
    }
    registerEvent(
        new KernelEvents.ApprovalNodePassedEvent(
            id().value(), Instant.now(), applyId, node.nodeOrder(), approverId, comment, completed));
    return completed;
  }

  /**
   * 兼容旧版静态审批人鉴权的终止驳回方法。
   */
  public void reject(String approverId, String reason) {
    NodeSnapshot node = currentPendingNode();
    boolean authorized =
        node.eligibleApprovers() != null && node.eligibleApprovers().contains(approverId);
    reject(approverId, reason, authorized);
  }

  /**
   * 审批驳回并终止单据（ApplyOrder 置为 REJECTED）。
   */
  public void reject(String approverId, String reason, boolean authorized) {
    NodeSnapshot node = requirePendingAndAuthorized(authorized);
    actions.add(new ApprovalAction(node.nodeOrder(), approverId, "REJECT", reason, Instant.now()));
    this.status = KernelEnums.ApprovalStatus.REJECTED;
    registerEvent(
        new KernelEvents.ApprovalRejectedEvent(
            id().value(), Instant.now(), applyId, node.nodeOrder(), approverId, reason));
  }

  /**
   * 审批退回申请人修改后重提（与直接终止 REJECTED 严格区分，当前审批实例置为 RETURNED）。
   */
  public void returnToApplicant(
      String approverId, String reason, String returnStepCode, boolean authorized) {
    NodeSnapshot node = requirePendingAndAuthorized(authorized);
    actions.add(
        new ApprovalAction(
            node.nodeOrder(), approverId, "RETURN_TO_APPLICANT", reason, Instant.now()));
    this.status = KernelEnums.ApprovalStatus.RETURNED;
    registerEvent(
        new KernelEvents.ApprovalReturnedEvent(
            id().value(),
            Instant.now(),
            applyId,
            node.nodeOrder(),
            approverId,
            reason,
            returnStepCode));
  }

  /**
   * 总部显式重算/转派在途审批路径（保留已通过节点历史，重算后续待审节点或重置路径，并记录审计事件）。
   */
  public void rerouteNodes(
      List<NodeSnapshot> newNodes, int newCurrentNodeIndex, String operatorId, String reason) {
    if (status != KernelEnums.ApprovalStatus.PENDING) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION)
          .withUserDetail("仅 PENDING 状态的审批实例支持路径重算");
    }
    if (newNodes == null || newNodes.isEmpty() || newCurrentNodeIndex < 0 || newCurrentNodeIndex >= newNodes.size()) {
      throw new DomainException(KernelError.NO_ELIGIBLE_APPROVER)
          .withUserDetail("重算后的审批路径不能为空");
    }
    this.nodes = List.copyOf(newNodes);
    this.currentNodeIndex = newCurrentNodeIndex;
    actions.add(new ApprovalAction(-1, operatorId, "REROUTE", reason, Instant.now()));
    registerEvent(
        new KernelEvents.ApprovalReroutedEvent(
            id().value(), Instant.now(), applyId, operatorId, reason, newNodes.size()));
  }

  /**
   * 申请人退回上一步修改时作废当前审批流程（与审批人业务驳回严格区分）。
   */
  public void cancel(String actorId, String reason) {
    if (status != KernelEnums.ApprovalStatus.PENDING) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    actions.add(new ApprovalAction(-1, actorId, "CANCEL", reason, Instant.now()));
    this.status = KernelEnums.ApprovalStatus.CANCELLED;
    registerEvent(
        new KernelEvents.ApprovalCancelledEvent(id().value(), Instant.now(), applyId, actorId, reason));
  }

  public NodeSnapshot currentPendingNode() {
    if (status != KernelEnums.ApprovalStatus.PENDING) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    return nodes.get(currentNodeIndex);
  }

  private NodeSnapshot requirePendingAndAuthorized(boolean authorized) {
    NodeSnapshot node = currentPendingNode();
    if (!authorized) {
      throw new DomainException(KernelError.APPROVER_NOT_AUTHORIZED);
    }
    return node;
  }

  public String applyId() {
    return applyId;
  }

  public String submitterId() {
    return submitterId;
  }

  public List<NodeSnapshot> nodes() {
    return nodes;
  }

  public int currentNodeIndex() {
    return currentNodeIndex;
  }

  public KernelEnums.ApprovalStatus status() {
    return status;
  }

  public List<ApprovalAction> actions() {
    return List.copyOf(actions);
  }

  public Instant createdAt() {
    return createdAt;
  }

  /**
   * 审批节点快照：
   * 固化机构范围与角色资格规则（targetOrgIds、targetPlanCodes、channel、roleCodes、excludedUserIds），
   * 兼容保留 eligibleApprovers 作为旧版快照或提示快照。
   */
  public record NodeSnapshot(
      int nodeOrder,
      String nodeName,
      KernelEnums.TargetScopeType targetScope,
      KernelEnums.PlanScopeType planScope,
      List<String> targetOrgIds,
      List<String> targetPlanCodes,
      String channel,
      List<String> roleCodes,
      List<String> excludedUserIds,
      KernelEnums.ApprovalSignMode signMode,
      List<String> eligibleApprovers) {

    /**
     * 兼容旧版 4 参数构造器
     */
    public NodeSnapshot(
        int nodeOrder,
        KernelEnums.PlanScopeType planScope,
        List<String> roleCodes,
        List<String> eligibleApprovers) {
      this(
          nodeOrder,
          null,
          null,
          planScope,
          List.of(),
          List.of(),
          "EXTERNAL",
          roleCodes == null ? List.of() : List.copyOf(roleCodes),
          List.of(),
          KernelEnums.ApprovalSignMode.ANY,
          eligibleApprovers == null ? List.of() : List.copyOf(eligibleApprovers));
    }

    public String effectiveScopeLabel() {
      if (targetScope != null) {
        return targetScope.name();
      }
      return planScope != null ? planScope.name() : KernelEnums.TargetScopeType.CURRENT_ORG.name();
    }

    public KernelPorts.ApprovalUserQueryPort.ApprovalEligibilityQuery toEligibilityQuery() {
      return new KernelPorts.ApprovalUserQueryPort.ApprovalEligibilityQuery(
          targetOrgIds == null ? List.of() : targetOrgIds,
          targetPlanCodes == null ? List.of() : targetPlanCodes,
          channel == null || channel.isBlank() ? "EXTERNAL" : channel,
          roleCodes == null ? List.of() : roleCodes,
          excludedUserIds == null ? List.of() : excludedUserIds);
    }
  }

  public record ApprovalAction(
      int nodeOrder, String approverId, String decision, String comment, Instant actedAt) {
  }
}
