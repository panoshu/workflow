package com.alpha.kernel.domain.model;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.core.exception.DomainException;
import com.alpha.kernel.domain.event.KernelEvents;
import com.alpha.kernel.domain.exception.KernelError;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class ApprovalInstance extends AggregateRoot<KernelIds.ApprovalId> {

  private final String applyId;
  private final String submitterId;
  private final List<NodeSnapshot> nodes;
  private final List<ApprovalAction> actions;
  private final Instant createdAt;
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
            first.planScope().name(),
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

  public boolean approve(String approverId, String comment) {
    NodeSnapshot node = requirePendingCurrentNode(approverId);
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

  public void reject(String approverId, String reason) {
    NodeSnapshot node = requirePendingCurrentNode(approverId);
    actions.add(new ApprovalAction(node.nodeOrder(), approverId, "REJECT", reason, Instant.now()));
    this.status = KernelEnums.ApprovalStatus.REJECTED;
    registerEvent(
        new KernelEvents.ApprovalRejectedEvent(
            id().value(), Instant.now(), applyId, node.nodeOrder(), approverId, reason));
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

  private NodeSnapshot requirePendingCurrentNode(String approverId) {
    if (status != KernelEnums.ApprovalStatus.PENDING) {
      throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
    }
    NodeSnapshot node = nodes.get(currentNodeIndex);
    if (!node.eligibleApprovers().contains(approverId)) {
      throw new DomainException(KernelError.APPROVER_NOT_AUTHORIZED);
    }
    return node;
  }

  public String applyId() { return applyId; }
  public String submitterId() { return submitterId; }
  public List<NodeSnapshot> nodes() { return nodes; }
  public int currentNodeIndex() { return currentNodeIndex; }
  public KernelEnums.ApprovalStatus status() { return status; }
  public List<ApprovalAction> actions() { return List.copyOf(actions); }
  public Instant createdAt() { return createdAt; }

  public record NodeSnapshot(
      int nodeOrder,
      KernelEnums.PlanScopeType planScope,
      List<String> roleCodes,
      List<String> eligibleApprovers) {}

  public record ApprovalAction(
      int nodeOrder, String approverId, String decision, String comment, Instant actedAt) {}
}
