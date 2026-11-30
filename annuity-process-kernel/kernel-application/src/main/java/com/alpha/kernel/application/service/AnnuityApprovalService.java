package com.alpha.kernel.application.service;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.WithBusinessId;
import com.alpha.kernel.application.profile.ProcessProfile;
import com.alpha.kernel.domain.exception.KernelError;
import com.alpha.kernel.domain.model.ApplyOrder;
import com.alpha.kernel.domain.model.ApprovalInstance;
import com.alpha.kernel.domain.model.KernelIds;
import com.alpha.kernel.domain.model.ProcessRule;
import com.alpha.kernel.domain.port.KernelPorts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 审批流转与外部系统受理应用服务（协调 ApplyOrder 与 ApprovalInstance 两个聚合的业务流转）。
 */
@Service
public class AnnuityApprovalService {

  private static final Logger log = LoggerFactory.getLogger(AnnuityApprovalService.class);

  private final IdGenerator idGenerator;
  private final DomainEventPublisher eventPublisher;
  private final KernelPorts.ApplyOrderRepository applyRepository;
  private final KernelPorts.ApprovalInstanceRepository approvalRepository;
  private final KernelPorts.ExternalBusinessPort externalPort;
  private final KernelPorts.ApproverDirectoryPort approverDirectory;
  private final KernelPorts.ReceiptDocumentPort receiptPort;
  private final AnnuityApplyQueryService queryService;

  public AnnuityApprovalService(
      IdGenerator idGenerator,
      DomainEventPublisher eventPublisher,
      KernelPorts.ApplyOrderRepository applyRepository,
      KernelPorts.ApprovalInstanceRepository approvalRepository,
      KernelPorts.ExternalBusinessPort externalPort,
      KernelPorts.ApproverDirectoryPort approverDirectory,
      KernelPorts.ReceiptDocumentPort receiptPort,
      AnnuityApplyQueryService queryService) {
    this.idGenerator = idGenerator;
    this.eventPublisher = eventPublisher;
    this.applyRepository = applyRepository;
    this.approvalRepository = approvalRepository;
    this.externalPort = externalPort;
    this.approverDirectory = approverDirectory;
    this.receiptPort = receiptPort;
    this.queryService = queryService;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#applyId")
  public ApplyOrder submitOrStartApproval(String applyId, String actorId) {
    ApplyOrder order = loadApply(applyId);
    ProcessProfile profile = queryService.resolveProfile(order);
    submitOrStartApprovalInternal(order, profile.toDomainRule(), actorId);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#applyId")
  public ApplyOrder approveNode(String applyId, String approverId, String comment) {
    ApplyOrder order = loadApply(applyId);
    ProcessProfile profile = queryService.resolveProfile(order);
    approveNodeInternal(order, profile.toDomainRule(), approverId, comment);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#applyId")
  public ApplyOrder rejectNode(String applyId, String approverId, String reason) {
    ApplyOrder order = loadApply(applyId);
    rejectNodeInternal(order, approverId, reason);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#applyId")
  public ApplyOrder handleExternalCallback(String applyId, String resultDesc) {
    ApplyOrder order = loadApply(applyId);
    order.markCompleted(resultDesc);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    return order;
  }

  /**
   * 供同一事务内的包级编排调用，避免 Spring AOP 同类/跨类重复事务开销。
   */
  void submitOrStartApprovalInternal(ApplyOrder order, ProcessRule rule, String actorId) {
    if (rule.requiresApproval()) {
      List<ApprovalInstance.NodeSnapshot> snapshots = new ArrayList<>();
      for (ProcessRule.ApprovalNodeSpec nodeSpec : rule.approval().nodes()) {
        List<String> eligible =
            approverDirectory.resolveApprovers(
                nodeSpec.planScope(),
                order.customerCode(),
                order.productCode(),
                order.planCode(),
                nodeSpec.specificPlanCode(),
                nodeSpec.roleScope(),
                nodeSpec.roleCodes(),
                order.operatorId());
        if (eligible.isEmpty()) {
          throw new BusinessException(KernelError.NO_ELIGIBLE_APPROVER)
              .withUserDetail("节点" + nodeSpec.nodeOrder());
        }
        snapshots.add(
            new ApprovalInstance.NodeSnapshot(
                nodeSpec.nodeOrder(), nodeSpec.planScope(), nodeSpec.roleCodes(), eligible));
      }

      ApprovalInstance approval =
          ApprovalInstance.start(
              idGenerator.nextId(KernelIds.ApprovalId.class),
              order.id().value(),
              order.operatorId(),
              snapshots);
      order.markPendingApproval(actorId);
      approvalRepository.save(approval);
      applyRepository.save(order);
      eventPublisher.publishFrom(order);
      eventPublisher.publishFrom(approval);
      log.info(
          "申请单进入审批流程: applyId={}, approvalId={}, nodes={}",
          order.id().value(),
          approval.id().value(),
          snapshots.size());
      return;
    }

    executeExternalSubmit(order, rule, actorId);
  }

  void approveNodeInternal(
      ApplyOrder order, ProcessRule rule, String approverId, String comment) {
    ApprovalInstance approval =
        approvalRepository
            .findByApplyId(order.id().value())
            .orElseThrow(() -> new BusinessException(KernelError.APPROVAL_NOT_FOUND));

    boolean allPassed = approval.approve(approverId, comment);
    approvalRepository.save(approval);
    eventPublisher.publishFrom(approval);

    if (allPassed) {
      order.markApproved(approverId);
      executeExternalSubmit(order, rule, approverId);
    }
  }

  void rejectNodeInternal(ApplyOrder order, String approverId, String reason) {
    ApprovalInstance approval =
        approvalRepository
            .findByApplyId(order.id().value())
            .orElseThrow(() -> new BusinessException(KernelError.APPROVAL_NOT_FOUND));

    approval.reject(approverId, reason);
    order.markRejected(approverId, reason);
    approvalRepository.save(approval);
    applyRepository.save(order);
    eventPublisher.publishFrom(approval);
    eventPublisher.publishFrom(order);
  }

  private void executeExternalSubmit(ApplyOrder order, ProcessRule rule, String actorId) {
    String acceptanceNo = externalPort.submitToExternal(order);
    String receiptTemplate =
        rule.receiptTemplateCode() != null
            ? rule.receiptTemplateCode()
            : "enterprise-annuity-enroll-template";
    String receiptFileId =
        receiptPort.generateAcceptanceReceipt(order, acceptanceNo, receiptTemplate, actorId);

    order.markAccepted(acceptanceNo, receiptFileId, actorId);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    log.info(
        "申请单受理成功并生成受理回执: applyId={}, acceptanceNo={}, receiptFileId={}",
        order.id().value(),
        acceptanceNo,
        receiptFileId);
  }

  private ApplyOrder loadApply(String applyId) {
    return applyRepository
        .findById(new KernelIds.ApplyId(applyId))
        .orElseThrow(() -> new BusinessException(KernelError.APPLY_NOT_FOUND));
  }
}
