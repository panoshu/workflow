package com.alpha.kernel.domain.event;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.domain.event.DomainEventType;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class KernelEvents {
  private KernelEvents() {
  }

  @DomainEventType("annuity.batch.created.v1")
  public record BatchCreatedEvent(
      String aggregateId, Instant occurredAt, String bizType,
      String customerCode, String productCode, String planCode, String operatorId
  ) implements DomainEvent {
  }

  @DomainEventType("annuity.apply.created.v1")
  public record ApplyCreatedEvent(
      String aggregateId, Instant occurredAt, String batchId, String bizType,
      String planCode, String parsedDataFileId, String operatorId
  ) implements DomainEvent {
  }

  @DomainEventType("annuity.apply.step.progressed.v1")
  public record ApplyStepProgressedEvent(
      String aggregateId, Instant occurredAt, String stepCode,
      String fromStatus, String toStatus, String operatorId, String detail
  ) implements DomainEvent {
  }

  @DomainEventType("annuity.apply.warning.confirmed.v1")
  public record ApplyWarningConfirmedEvent(
      String aggregateId, Instant occurredAt, String operatorId, List<String> confirmedMessages
  ) implements DomainEvent {
  }

  @DomainEventType("annuity.apply.materials.bound.v1")
  public record ApplyMaterialsBoundEvent(
      String aggregateId, Instant occurredAt, List<String> materialFileIds, String operatorId
  ) implements DomainEvent {
  }

  @DomainEventType("annuity.approval.started.v1")
  public record ApprovalStartedEvent(
      String aggregateId, Instant occurredAt, String applyId,
      int nodeOrder, String planScope, List<String> roleCodes, List<String> eligibleApprovers
  ) implements DomainEvent {
  }

  @DomainEventType("annuity.approval.node.passed.v1")
  public record ApprovalNodePassedEvent(
      String aggregateId, Instant occurredAt, String applyId,
      int nodeOrder, String approverId, String comment, boolean flowCompleted
  ) implements DomainEvent {
  }

  @DomainEventType("annuity.approval.rejected.v1")
  public record ApprovalRejectedEvent(
      String aggregateId, Instant occurredAt, String applyId,
      int nodeOrder, String approverId, String reason
  ) implements DomainEvent {
  }

  @DomainEventType("annuity.apply.accepted.v1")
  public record ApplyAcceptedEvent(
      String aggregateId, Instant occurredAt, String acceptanceNo,
      String receiptFileId, List<String> materialFileIds, Map<String, String> context
  ) implements DomainEvent {
  }

  @DomainEventType("annuity.apply.completed.v1")
  public record ApplyCompletedEvent(
      String aggregateId, Instant occurredAt, String acceptanceNo, String externalResult
  ) implements DomainEvent {
  }
}
