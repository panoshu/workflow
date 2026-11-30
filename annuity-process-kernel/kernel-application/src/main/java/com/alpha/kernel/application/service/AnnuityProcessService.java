package com.alpha.kernel.application.service;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.WithBusinessId;
import com.alpha.file.api.client.FileServiceClient;
import com.alpha.file.api.dto.FileDtos;
import com.alpha.kernel.application.profile.ProcessProfile;
import com.alpha.kernel.domain.exception.KernelError;
import com.alpha.kernel.domain.model.*;
import com.alpha.kernel.domain.port.KernelPorts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class AnnuityProcessService {

  private static final Logger log = LoggerFactory.getLogger(AnnuityProcessService.class);

  private final IdGenerator idGenerator;
  private final BusinessIdContext businessIdContext;
  private final DomainEventPublisher eventPublisher;
  private final KernelPorts.BusinessBatchRepository batchRepository;
  private final KernelPorts.ApplyOrderRepository applyRepository;
  private final KernelPorts.ApprovalInstanceRepository approvalRepository;
  private final KernelPorts.ExternalBusinessPort externalPort;
  private final KernelPorts.ApproverDirectoryPort approverDirectory;
  private final ProcessProfile.Repository profileRepository;
  private final FileServiceClient fileServiceClient;

  public AnnuityProcessService(
      IdGenerator idGenerator,
      BusinessIdContext businessIdContext,
      DomainEventPublisher eventPublisher,
      KernelPorts.BusinessBatchRepository batchRepository,
      KernelPorts.ApplyOrderRepository applyRepository,
      KernelPorts.ApprovalInstanceRepository approvalRepository,
      KernelPorts.ExternalBusinessPort externalPort,
      KernelPorts.ApproverDirectoryPort approverDirectory,
      ProcessProfile.Repository profileRepository,
      FileServiceClient fileServiceClient) {
    this.idGenerator = idGenerator;
    this.businessIdContext = businessIdContext;
    this.eventPublisher = eventPublisher;
    this.batchRepository = batchRepository;
    this.applyRepository = applyRepository;
    this.approvalRepository = approvalRepository;
    this.externalPort = externalPort;
    this.approverDirectory = approverDirectory;
    this.profileRepository = profileRepository;
    this.fileServiceClient = fileServiceClient;
  }

  @Transactional(rollbackFor = Exception.class)
  public BusinessBatch enterMenuAndCreateBatch(
      String bizType, String customerCode, String productCode, String planCode,
      KernelEnums.OperationMode mode, String accountManagerCode, String operatorId) {
    if (applyRepository.existsInTransitConflict(bizType, planCode)) {
      throw new BusinessException(KernelError.BIZ_CONFLICT_IN_TRANSIT).withUserDetail("本系统存在在途业务");
    }
    KernelPorts.ConflictCheckResult ext = externalPort.checkConflict(bizType, customerCode, planCode);
    if (!ext.allowed()) {
      throw new BusinessException(KernelError.BIZ_CONFLICT_IN_TRANSIT).withUserDetail(ext.reason());
    }

    KernelIds.BatchId batchId = idGenerator.nextId(KernelIds.BatchId.class);
    return businessIdContext.callWith(batchId, () -> {
      BusinessBatch batch = BusinessBatch.create(
          batchId, bizType, customerCode, productCode, planCode, mode, accountManagerCode, operatorId);
      batchRepository.save(batch);
      eventPublisher.publishFrom(batch);
      log.info("创建业务批次成功: batchId={}, bizType={}, customerCode={}, planCode={}",
          batchId.value(), bizType, customerCode, planCode);
      return batch;
    });
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId(value = "#batchId")
  public List<ApplyOrder> createAppliesFromSplits(String batchId, Map<String, String> planToParsedFileId) {
    BusinessBatch batch = batchRepository.findById(new KernelIds.BatchId(batchId))
        .orElseThrow(() -> new BusinessException(KernelError.BATCH_NOT_FOUND));

    List<ApplyOrder> created = new ArrayList<>();
    for (Map.Entry<String, String> entry : planToParsedFileId.entrySet()) {
      KernelIds.ApplyId applyId = idGenerator.nextId(KernelIds.ApplyId.class);
      ApplyOrder order =
          businessIdContext.callWith(
              applyId,
              () -> {
                ApplyOrder createdOrder =
                    ApplyOrder.create(
                        applyId,
                        batchId,
                        batch.bizType(),
                        batch.customerCode(),
                        batch.productCode(),
                        entry.getKey(),
                        batch.operationMode(),
                        batch.accountManagerCode(),
                        batch.operatorId(),
                        entry.getValue());
                applyRepository.save(createdOrder);
                eventPublisher.publishFrom(createdOrder);
                return createdOrder;
              });
      batch.attachApply(applyId.value());
      created.add(order);
    }
    batchRepository.save(batch);
    log.info("批次拆单完成: batchId={}, applyCount={}", batchId, created.size());
    return created;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId(value = "#applyId")
  public ApplyOrder validateApply(String applyId, String actorId) {
    ApplyOrder order = loadApply(applyId);
    KernelPorts.ValidationOutcome outcome = externalPort.validateBusiness(order);
    order.recordValidation(outcome.blockers(), outcome.warnings(), actorId);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId(value = "#applyId")
  public ApplyOrder confirmWarnings(String applyId, String actorId) {
    ApplyOrder order = loadApply(applyId);
    order.confirmWarnings(actorId);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId(value = "#applyId")
  public ApplyOrder bindMaterials(String applyId, List<String> materialFileIds, String actorId) {
    ApplyOrder order = loadApply(applyId);
    order.bindMaterials(materialFileIds, actorId);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId(value = "#applyId")
  public ApplyOrder submitOrStartApproval(String applyId, String actorId) {
    ApplyOrder order = loadApply(applyId);
    ProcessProfile profile = profileRepository.resolve(
        order.bizType(), order.customerCode(), order.productCode(),
        order.planCode(), order.operationMode(), order.accountManagerCode());

    if (profile.approval() != null && profile.approval().enabled()
        && profile.approval().nodes() != null && !profile.approval().nodes().isEmpty()) {
      List<ApprovalInstance.NodeSnapshot> snapshots = new ArrayList<>();
      for (ProcessProfile.ApprovalNodeRule rule : profile.approval().nodes()) {
        List<String> eligible = approverDirectory.resolveApprovers(
            rule.planScope(), order.customerCode(), order.productCode(), order.planCode(),
            rule.specificPlanCode(), rule.roleScope(), rule.roleCodes(), order.operatorId());
        if (eligible.isEmpty()) {
          throw new BusinessException(KernelError.NO_ELIGIBLE_APPROVER)
              .withUserDetail("节点" + rule.nodeOrder());
        }
        snapshots.add(new ApprovalInstance.NodeSnapshot(
            rule.nodeOrder(), rule.planScope(), rule.roleCodes(), eligible));
      }
      ApprovalInstance approval = ApprovalInstance.start(
          idGenerator.nextId(KernelIds.ApprovalId.class), order.id().value(), order.operatorId(), snapshots);
      order.markPendingApproval(actorId);
      approvalRepository.save(approval);
      applyRepository.save(order);
      eventPublisher.publishFrom(order);
      eventPublisher.publishFrom(approval);
      log.info("申请单进入审批流程: applyId={}, approvalId={}, nodes={}",
          order.id().value(), approval.id().value(), snapshots.size());
      return order;
    }

    return executeExternalSubmit(order, profile, actorId);
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId(value = "#applyId")
  public ApplyOrder approveNode(String applyId, String approverId, String comment) {
    ApplyOrder order = loadApply(applyId);
    ApprovalInstance approval = approvalRepository.findByApplyId(applyId)
        .orElseThrow(() -> new BusinessException(KernelError.APPROVAL_NOT_FOUND));

    boolean allPassed = approval.approve(approverId, comment);
    approvalRepository.save(approval);
    eventPublisher.publishFrom(approval);

    if (allPassed) {
      order.markApproved(approverId);
      ProcessProfile profile = profileRepository.resolve(
          order.bizType(), order.customerCode(), order.productCode(),
          order.planCode(), order.operationMode(), order.accountManagerCode());
      return executeExternalSubmit(order, profile, approverId);
    }
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId(value = "#applyId")
  public ApplyOrder rejectNode(String applyId, String approverId, String reason) {
    ApplyOrder order = loadApply(applyId);
    ApprovalInstance approval = approvalRepository.findByApplyId(applyId)
        .orElseThrow(() -> new BusinessException(KernelError.APPROVAL_NOT_FOUND));

    approval.reject(approverId, reason);
    order.markRejected(approverId, reason);
    approvalRepository.save(approval);
    applyRepository.save(order);
    eventPublisher.publishFrom(approval);
    eventPublisher.publishFrom(order);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId(value = "#applyId")
  public ApplyOrder handleExternalCallback(String applyId, String resultDesc) {
    ApplyOrder order = loadApply(applyId);
    order.markCompleted(resultDesc);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    return order;
  }

  private ApplyOrder executeExternalSubmit(ApplyOrder order, ProcessProfile profile, String actorId) {
    String acceptanceNo = externalPort.submitToExternal(order);
    String receiptTemplate = profile.receiptTemplateCode() != null
        ? profile.receiptTemplateCode()
        : "enterprise-annuity-enroll-template";
    String receiptFileId = fileServiceClient.generateFromTemplate(new FileDtos.FileGenerateRequest(
        order.bizType(),
        Map.of("planCode", order.planCode()),
        receiptTemplate,
        "PDF",
        "受理回执_" + acceptanceNo + ".pdf",
        actorId,
        Map.of("planCode", order.planCode(), "customerName", order.customerCode(), "acceptanceNo", acceptanceNo),
        List.of())).data().fileId();

    order.markAccepted(acceptanceNo, receiptFileId, actorId);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    log.info("申请单受理成功并生成受理回执: applyId={}, acceptanceNo={}, receiptFileId={}",
        order.id().value(), acceptanceNo, receiptFileId);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId(value = "#applyId")
  public ApplyOrder markFormParseFailed(String applyId, String errorReportFileId, int errorCount, String actorId) {
    ApplyOrder order = loadApply(applyId);
    order.markFormParseFailed(errorReportFileId, errorCount, actorId);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId(value = "#applyId")
  public ApplyOrder reuploadParsedForm(String applyId, String newParsedDataFileId, String actorId) {
    ApplyOrder order = loadApply(applyId);
    order.refreshParsedForm(newParsedDataFileId, actorId);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    return order;
  }

  /**
   * 统一流程推进/回退入口：前端只需传 applyId + direction(NEXT/PREV) + payload，
   * 具体流转到哪一步完全由内核结合当前状态与 ProcessProfile 配置动态路由。
   */
  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId(value = "#applyId")
  @SuppressWarnings("unchecked")
  public ProcessSnapshot advance(
      String applyId,
      KernelEnums.TransitionDirection direction,
      Map<String, Object> payload,
      String operatorId) {
    ApplyOrder order = loadApply(applyId);
    ProcessProfile profile = profileRepository.resolve(
        order.bizType(), order.customerCode(), order.productCode(),
        order.planCode(), order.operationMode(), order.accountManagerCode());
    Map<String, Object> data = payload == null ? Map.of() : payload;

    if (direction == KernelEnums.TransitionDirection.PREV) {
      handleRollback(order, profile, operatorId, (String) data.get("reason"));
      return getProcessSnapshot(applyId);
    }

    switch (order.status()) {
      case DRAFT, FORM_PARSE_FAILED -> {
        Object newFileId = data.get("parsedDataFileId");
        if (newFileId != null) {
          order.refreshParsedForm(String.valueOf(newFileId), operatorId);
          applyRepository.save(order);
          eventPublisher.publishFrom(order);
        }
        // 自动推进至外部业务校验（若配置跳过材料则直接到 READY_TO_SUBMIT）
        validateApply(applyId, operatorId);
        ApplyOrder afterVal = loadApply(applyId);
        if (afterVal.status() == KernelEnums.ApplyStatus.MATERIALS_PENDING && !hasStep(profile, "MATERIAL_COLLECT")) {
          afterVal.bindMaterials(List.of(), operatorId);
          applyRepository.save(afterVal);
          eventPublisher.publishFrom(afterVal);
        }
      }
      case BLOCKED_FIX_REQUIRED -> validateApply(applyId, operatorId);
      case CONFIRM_REQUIRED -> {
        confirmWarnings(applyId, operatorId);
        if (!hasStep(profile, "MATERIAL_COLLECT")) {
          ApplyOrder afterConf = loadApply(applyId);
          afterConf.bindMaterials(List.of(), operatorId);
          applyRepository.save(afterConf);
          eventPublisher.publishFrom(afterConf);
        }
      }
      case MATERIALS_PENDING, EXTERNAL_VALIDATED -> {
        List<String> fileIds = (List<String>) data.getOrDefault("materialFileIds", List.of());
        bindMaterials(applyId, fileIds, operatorId);
      }
      case READY_TO_SUBMIT -> submitOrStartApproval(applyId, operatorId);
      case PENDING_APPROVAL -> {
        String decision = String.valueOf(data.getOrDefault("decision", "APPROVE"));
        String comment = String.valueOf(data.getOrDefault("comment", ""));
        if ("REJECT".equalsIgnoreCase(decision)) {
          rejectNode(applyId, operatorId, comment);
        } else {
          approveNode(applyId, operatorId, comment);
        }
      }
      default -> throw new BusinessException(KernelError.INVALID_STATE_TRANSITION);
    }
    return getProcessSnapshot(applyId);
  }

  private void handleRollback(ApplyOrder order, ProcessProfile profile, String operatorId, String reason) {
    KernelEnums.ApplyStatus target = switch (order.status()) {
      case READY_TO_SUBMIT -> hasStep(profile, "MATERIAL_COLLECT")
          ? KernelEnums.ApplyStatus.MATERIALS_PENDING
          : KernelEnums.ApplyStatus.DRAFT;
      case MATERIALS_PENDING, CONFIRM_REQUIRED, BLOCKED_FIX_REQUIRED -> KernelEnums.ApplyStatus.DRAFT;
      default -> throw new BusinessException(KernelError.INVALID_STATE_TRANSITION);
    };
    order.rollbackTo(target, target.name(), operatorId, reason);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
  }

  private boolean hasStep(ProcessProfile profile, String stepCode) {
    return profile.steps() != null && profile.steps().contains(stepCode);
  }

  public ProcessSnapshot getProcessSnapshot(String applyId) {
    ApplyOrder order = loadApply(applyId);
    ProcessProfile profile = profileRepository.resolve(
        order.bizType(), order.customerCode(), order.productCode(),
        order.planCode(), order.operationMode(), order.accountManagerCode());

    List<String> requiredMaterials = (order.status() == KernelEnums.ApplyStatus.MATERIALS_PENDING
        || order.status() == KernelEnums.ApplyStatus.READY_TO_SUBMIT)
        ? externalPort.queryRequiredMaterials(order)
        : List.of();

    List<String> approvers = List.of();
    if (order.status() == KernelEnums.ApplyStatus.PENDING_APPROVAL) {
      approvers = approvalRepository.findByApplyId(applyId)
          .map(a -> a.nodes().get(a.currentNodeIndex()).eligibleApprovers())
          .orElse(List.of());
    }

    return new ProcessSnapshot(
        order.id().value(), order.batchId(), order.bizType(), order.planCode(),
        order.status(), order.nextHumanAction(),
        order.parsedDataFileId(), order.errorReportFileId(),
        order.blockerMessages(), order.warningMessages(), order.warningsConfirmed(),
        requiredMaterials, order.materialFileIds(), approvers,
        order.acceptanceNo(), order.receiptFileId(), profile.uiSchema());
  }

  private ApplyOrder loadApply(String applyId) {
    return applyRepository.findById(new KernelIds.ApplyId(applyId))
        .orElseThrow(() -> new BusinessException(KernelError.APPLY_NOT_FOUND));
  }
}
