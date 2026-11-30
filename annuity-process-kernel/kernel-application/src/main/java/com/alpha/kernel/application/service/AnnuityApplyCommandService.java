package com.alpha.kernel.application.service;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.WithBusinessId;
import com.alpha.kernel.application.profile.ProcessProfile;
import com.alpha.kernel.domain.exception.KernelError;
import com.alpha.kernel.domain.model.*;
import com.alpha.kernel.domain.port.KernelPorts;
import com.alpha.kernel.domain.service.ApplyFlowPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 业务申请单主流程命令服务：负责批次创建、拆单、校验、材料绑定与统一状态推进（advance）。
 * 外层 public 用例统一管理事务与 BusinessId 上下文，内层私有编排直接操作内存聚合根，彻底避免自调用与重复查库。
 */
@Service
public class AnnuityApplyCommandService {

  private static final Logger log = LoggerFactory.getLogger(AnnuityApplyCommandService.class);

  private final IdGenerator idGenerator;
  private final BusinessIdContext businessIdContext;
  private final DomainEventPublisher eventPublisher;
  private final KernelPorts.BusinessBatchRepository batchRepository;
  private final KernelPorts.ApplyOrderRepository applyRepository;
  private final KernelPorts.ExternalBusinessPort externalPort;
  private final ApplyFlowPolicy flowPolicy;
  private final AnnuityApprovalService approvalService;
  private final AnnuityApplyQueryService queryService;

  public AnnuityApplyCommandService(
      IdGenerator idGenerator,
      BusinessIdContext businessIdContext,
      DomainEventPublisher eventPublisher,
      KernelPorts.BusinessBatchRepository batchRepository,
      KernelPorts.ApplyOrderRepository applyRepository,
      KernelPorts.ExternalBusinessPort externalPort,
      ApplyFlowPolicy flowPolicy,
      AnnuityApprovalService approvalService,
      AnnuityApplyQueryService queryService) {
    this.idGenerator = idGenerator;
    this.businessIdContext = businessIdContext;
    this.eventPublisher = eventPublisher;
    this.batchRepository = batchRepository;
    this.applyRepository = applyRepository;
    this.externalPort = externalPort;
    this.flowPolicy = flowPolicy;
    this.approvalService = approvalService;
    this.queryService = queryService;
  }

  @Transactional(rollbackFor = Exception.class)
  public BusinessBatch enterMenuAndCreateBatch(
      String bizType,
      String customerCode,
      String productCode,
      String planCode,
      KernelEnums.OperationMode mode,
      String accountManagerCode,
      String operatorId) {
    if (applyRepository.existsInTransitConflict(bizType, planCode)) {
      throw new BusinessException(KernelError.BIZ_CONFLICT_IN_TRANSIT).withUserDetail("本系统存在在途业务");
    }
    KernelPorts.ConflictCheckResult ext =
        externalPort.checkConflict(bizType, customerCode, planCode);
    if (!ext.allowed()) {
      throw new BusinessException(KernelError.BIZ_CONFLICT_IN_TRANSIT).withUserDetail(ext.reason());
    }

    KernelIds.BatchId batchId = idGenerator.nextId(KernelIds.BatchId.class);
    return businessIdContext.callWith(
        batchId,
        () -> {
          BusinessBatch batch =
              BusinessBatch.create(
                  batchId,
                  bizType,
                  customerCode,
                  productCode,
                  planCode,
                  mode,
                  accountManagerCode,
                  operatorId);
          batchRepository.save(batch);
          eventPublisher.publishFrom(batch);
          log.info(
              "创建业务批次成功: batchId={}, bizType={}, customerCode={}, planCode={}",
              batchId.value(),
              bizType,
              customerCode,
              planCode);
          return batch;
        });
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#batchId")
  public List<ApplyOrder> createAppliesFromSplits(
      String batchId, Map<String, String> planToParsedFileId) {
    BusinessBatch batch =
        batchRepository
            .findById(new KernelIds.BatchId(batchId))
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
  @WithBusinessId("#applyId")
  public ApplyOrder markFormParseFailed(
      String applyId, String errorReportFileId, int errorCount, String actorId) {
    ApplyOrder order = loadApply(applyId);
    order.markFormParseFailed(errorReportFileId, errorCount, actorId);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#applyId")
  public ApplyOrder reuploadParsedForm(String applyId, String newParsedDataFileId, String actorId) {
    ApplyOrder order = loadApply(applyId);
    order.refreshParsedForm(newParsedDataFileId, actorId);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#applyId")
  public ApplyOrder validateApply(String applyId, String actorId) {
    ApplyOrder order = loadApply(applyId);
    doValidate(order, actorId);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#applyId")
  public ApplyOrder confirmWarnings(String applyId, String actorId) {
    ApplyOrder order = loadApply(applyId);
    order.confirmWarnings(actorId);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    return order;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#applyId")
  public ApplyOrder bindMaterials(String applyId, List<String> materialFileIds, String actorId) {
    ApplyOrder order = loadApply(applyId);
    order.bindMaterials(materialFileIds, actorId);
    applyRepository.save(order);
    eventPublisher.publishFrom(order);
    return order;
  }

  /**
   * 统一流程推进/回退入口：单次加载聚合、内存中推进状态机、统一持久化并发布领域事件。
   */
  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#applyId")
  @SuppressWarnings("unchecked")
  public ProcessSnapshot advance(
      String applyId,
      KernelEnums.TransitionDirection direction,
      Map<String, Object> payload,
      String operatorId) {
    ApplyOrder order = loadApply(applyId);
    ProcessProfile profile = queryService.resolveProfile(order);
    ProcessRule rule = profile.toDomainRule();
    Map<String, Object> data = payload == null ? Map.of() : payload;

    if (direction == KernelEnums.TransitionDirection.PREV) {
      flowPolicy.rollbackToPreviousStep(order, rule, operatorId, (String) data.get("reason"));
      applyRepository.save(order);
      eventPublisher.publishFrom(order);
      return queryService.projectSnapshot(order, profile);
    }

    switch (order.status()) {
      case DRAFT, FORM_PARSE_FAILED -> {
        Object newFileId = data.get("parsedDataFileId");
        if (newFileId != null) {
          order.refreshParsedForm(String.valueOf(newFileId), operatorId);
        }
        doValidate(order, operatorId);
        flowPolicy.autoSkipMaterialsIfUnconfigured(order, rule, operatorId);
        applyRepository.save(order);
        eventPublisher.publishFrom(order);
      }
      case BLOCKED_FIX_REQUIRED -> {
        doValidate(order, operatorId);
        flowPolicy.autoSkipMaterialsIfUnconfigured(order, rule, operatorId);
        applyRepository.save(order);
        eventPublisher.publishFrom(order);
      }
      case CONFIRM_REQUIRED -> {
        order.confirmWarnings(operatorId);
        flowPolicy.autoSkipMaterialsIfUnconfigured(order, rule, operatorId);
        applyRepository.save(order);
        eventPublisher.publishFrom(order);
      }
      case MATERIALS_PENDING, EXTERNAL_VALIDATED -> {
        List<String> fileIds = (List<String>) data.getOrDefault("materialFileIds", List.of());
        order.bindMaterials(fileIds, operatorId);
        applyRepository.save(order);
        eventPublisher.publishFrom(order);
      }
      case READY_TO_SUBMIT -> approvalService.submitOrStartApprovalInternal(order, rule, operatorId);
      case PENDING_APPROVAL -> {
        String decision = String.valueOf(data.getOrDefault("decision", "APPROVE"));
        String comment = String.valueOf(data.getOrDefault("comment", ""));
        if ("REJECT".equalsIgnoreCase(decision)) {
          approvalService.rejectNodeInternal(order, operatorId, comment);
        } else {
          approvalService.approveNodeInternal(order, rule, operatorId, comment);
        }
      }
      default -> throw new BusinessException(KernelError.INVALID_STATE_TRANSITION);
    }

    return queryService.projectSnapshot(order, profile);
  }

  private void doValidate(ApplyOrder order, String actorId) {
    KernelPorts.ValidationOutcome outcome = externalPort.validateBusiness(order);
    order.recordValidation(outcome.blockers(), outcome.warnings(), actorId);
  }

  private ApplyOrder loadApply(String applyId) {
    return applyRepository
        .findById(new KernelIds.ApplyId(applyId))
        .orElseThrow(() -> new BusinessException(KernelError.APPLY_NOT_FOUND));
  }
}
