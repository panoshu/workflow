package com.alpha.kernel.application.service;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.WithBusinessId;
import com.alpha.kernel.application.port.StepUiSchemaPort;
import com.alpha.kernel.application.profile.ProcessProfile;
import com.alpha.kernel.domain.exception.KernelError;
import com.alpha.kernel.domain.model.*;
import com.alpha.kernel.domain.port.KernelPorts;
import com.alpha.kernel.domain.service.ProcessOrchestrationDomainService;
import com.alpha.kernel.domain.spi.ProcessStepHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 通用轻量化 SPI 步骤编排引擎：
 * 1. 启动流程时根据六维上下文（含 bizType）匹配 ProcessProfile 的 steps 序列；
 * 2. 自动连续推进所有无挂起步骤，遇到 SuspendForHuman / SuspendForAsync / Block 时持久化并停止；
 * 3. 支持前端拉取状态后通过 advance() 提交人工操作推进，或通过 resumeByAsyncEvent() 由领域事件异步唤醒；
 * 4. 委托 ProcessOrchestrationDomainService 执行智能回退与逆序补偿，并发布事件驱动批次统计聚合更新。
 */
@Service
public class ProcessEngineService {

  private static final Logger log = LoggerFactory.getLogger(ProcessEngineService.class);
  private static final int MAX_AUTO_CHAIN_STEPS = 32;

  private final IdGenerator idGenerator;
  private final BusinessIdContext businessIdContext;
  private final DomainEventPublisher outboxEventPublisher;
  private final ApplicationEventPublisher springEventPublisher;
  private final KernelPorts.BusinessBatchRepository batchRepository;
  private final KernelPorts.ApplyOrderRepository applyRepository;
  private final KernelPorts.ApprovalInstanceRepository approvalRepository;
  private final KernelPorts.ExternalBusinessPort externalPort;
  private final ProcessProfile.Repository profileRepository;
  private final ProcessOrchestrationDomainService orchestrationDomainService;
  private final Map<String, ProcessStepHandler> handlerRegistry;
  private StepUiSchemaPort stepUiSchemaPort;

  public ProcessEngineService(
      IdGenerator idGenerator,
      BusinessIdContext businessIdContext,
      DomainEventPublisher outboxEventPublisher,
      ApplicationEventPublisher springEventPublisher,
      KernelPorts.BusinessBatchRepository batchRepository,
      KernelPorts.ApplyOrderRepository applyRepository,
      KernelPorts.ApprovalInstanceRepository approvalRepository,
      KernelPorts.ExternalBusinessPort externalPort,
      ProcessProfile.Repository profileRepository,
      ProcessOrchestrationDomainService orchestrationDomainService,
      List<ProcessStepHandler> handlers) {
    this.idGenerator = idGenerator;
    this.businessIdContext = businessIdContext;
    this.outboxEventPublisher = outboxEventPublisher;
    this.springEventPublisher = springEventPublisher;
    this.batchRepository = batchRepository;
    this.applyRepository = applyRepository;
    this.approvalRepository = approvalRepository;
    this.externalPort = externalPort;
    this.profileRepository = profileRepository;
    this.orchestrationDomainService = orchestrationDomainService;
    this.handlerRegistry =
        handlers.stream()
            .collect(
                Collectors.toUnmodifiableMap(
                    ProcessStepHandler::stepCode,
                    Function.identity(),
                    (a, b) -> {
                      throw new IllegalStateException("重复注册的步骤处理器 stepCode=" + a.stepCode());
                    }));
  }

  @Autowired(required = false)
  public void setStepUiSchemaPort(StepUiSchemaPort stepUiSchemaPort) {
    this.stepUiSchemaPort = stepUiSchemaPort;
  }

  @Transactional(rollbackFor = Exception.class)
  public BusinessBatch createBatch(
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
    return executeBoundToRequestOrScope(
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
          publishAllEvents(batch);
          log.info(
              "创建业务批次成功: batchId={}, bizType={}, customerCode={}, planCode={}",
              batchId.value(),
              bizType,
              customerCode,
              planCode);
          return batch;
        });
  }

  /**
   * 整批作废：作废批次并同步终止该批次下所有尚未外部受理的在途子申请单。
   */
  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#batchId")
  public BusinessBatch cancelBatch(String batchId, String operatorId, String reason) {
    BusinessBatch batch =
        batchRepository
            .findById(new KernelIds.BatchId(batchId))
            .orElseThrow(() -> new BusinessException(KernelError.BATCH_NOT_FOUND));

    batch.cancel(operatorId, reason);
    List<ApplyOrder> children = applyRepository.findByBatchId(batchId);
    for (ApplyOrder child : children) {
      if (child.status().isInTransit()) {
        if (child.acceptanceNo() != null) {
          throw new BusinessException(KernelError.INVALID_STATE_TRANSITION)
              .withUserDetail("子申请单 [" + child.id().value() + "] 已提交外部核心受理，不允许整批作废");
        }
        approvalRepository
            .findPendingByApplyId(child.id().value())
            .ifPresent(
                approval -> {
                  approval.cancel(operatorId, "批次整批作废: " + reason);
                  approvalRepository.save(approval);
                  publishAllEvents(approval);
                });
        child.reject(operatorId, "批次整批作废: " + reason);
        applyRepository.save(child);
        // 批次已主动作废，仅发 Outbox 审计事件
        outboxEventPublisher.publishFrom(child);
      }
    }

    batchRepository.save(batch);
    publishAllEvents(batch);
    return batch;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#batchId")
  public List<ProcessSnapshot> startAppliesFromSplits(
      String batchId, Map<String, Map<String, Object>> planToInitialAttributes) {
    BusinessBatch batch =
        batchRepository
            .findById(new KernelIds.BatchId(batchId))
            .orElseThrow(() -> new BusinessException(KernelError.BATCH_NOT_FOUND));

    List<ProcessSnapshot> snapshots = new ArrayList<>();
    for (Map.Entry<String, Map<String, Object>> entry : planToInitialAttributes.entrySet()) {
      String targetPlanCode = entry.getKey();
      KernelIds.ApplyId applyId = idGenerator.nextId(KernelIds.ApplyId.class);

      ProcessSnapshot snapshot =
          businessIdContext.callWith(
              applyId,
              () -> {
                ProcessProfile profile =
                    profileRepository.resolve(
                        batch.bizType(),
                        batch.customerCode(),
                        batch.productCode(),
                        targetPlanCode,
                        batch.operationMode(),
                        batch.accountManagerCode());

                ApplyOrder order =
                    ApplyOrder.create(
                        applyId,
                        batchId,
                        batch.bizType(),
                        batch.customerCode(),
                        batch.productCode(),
                        targetPlanCode,
                        batch.operationMode(),
                        batch.accountManagerCode(),
                        batch.operatorId(),
                        profile.steps(),
                        entry.getValue());

                runPipeline(
                    order,
                    profile.toDomainRule(),
                    batch.operatorId(),
                    ProcessStepHandler.TriggerMode.AUTO_ENTER,
                    Map.of());

                applyRepository.save(order);
                publishAllEvents(order);
                return toSnapshot(order, profile);
              });

      batch.attachApply(applyId.value());
      snapshots.add(snapshot);
    }
    batchRepository.save(batch);
    return snapshots;
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#applyId")
  public ProcessSnapshot advance(
      String applyId,
      KernelEnums.TransitionDirection direction,
      Map<String, Object> inputs,
      String operatorId) {
    ApplyOrder order = loadApply(applyId);
    ProcessProfile profile = resolveProfile(order);
    ProcessRule rule = profile.toDomainRule();
    Map<String, Object> safeInputs = inputs == null ? Map.of() : inputs;

    if (direction == KernelEnums.TransitionDirection.PREV) {
      orchestrationDomainService.rollbackToPreviousInteractiveStep(
          order, rule, handlerRegistry, operatorId, (String) safeInputs.get("reason"));
      runPipeline(
          order, rule, operatorId, ProcessStepHandler.TriggerMode.ROLLBACK_LANDED, Map.of());
      applyRepository.save(order);
      publishAllEvents(order);
      return toSnapshot(order, profile);
    }

    if (order.status() != StepExecutionModels.OrderLifecycleStatus.WAITING_HUMAN) {
      throw new BusinessException(KernelError.INVALID_STATE_TRANSITION);
    }

    runPipeline(
        order, rule, operatorId, ProcessStepHandler.TriggerMode.HUMAN_ADVANCE, safeInputs);
    applyRepository.save(order);
    publishAllEvents(order);
    return toSnapshot(order, profile);
  }

  @Transactional(rollbackFor = Exception.class)
  @WithBusinessId("#applyId")
  public ProcessSnapshot resumeByAsyncEvent(
      String applyId, String eventType, Map<String, Object> eventPayload, String actorId) {
    ApplyOrder order = loadApply(applyId);
    if (order.status() != StepExecutionModels.OrderLifecycleStatus.WAITING_ASYNC
        || (order.waitingEventType() != null && !order.waitingEventType().equals(eventType))) {
      log.debug(
          "忽略不匹配的异步唤醒事件: applyId={}, status={}, waiting={}, actual={}",
          applyId,
          order.status(),
          order.waitingEventType(),
          eventType);
      return toSnapshot(order, resolveProfile(order));
    }

    ProcessProfile profile = resolveProfile(order);
    runPipeline(
        order,
        profile.toDomainRule(),
        actorId,
        ProcessStepHandler.TriggerMode.ASYNC_RESUME,
        eventPayload == null ? Map.of() : eventPayload);
    applyRepository.save(order);
    publishAllEvents(order);
    return toSnapshot(order, profile);
  }

  @Transactional(readOnly = true)
  public ProcessSnapshot getSnapshot(String applyId) {
    ApplyOrder order = loadApply(applyId);
    return toSnapshot(order, resolveProfile(order));
  }

  @Transactional(readOnly = true)
  public List<ProcessSnapshot> getBatchSnapshots(String batchId) {
    return applyRepository.findByBatchId(batchId).stream()
        .map(order -> toSnapshot(order, resolveProfile(order)))
        .toList();
  }

  @Transactional(readOnly = true)
  public BusinessBatch getBatch(String batchId) {
    return batchRepository
        .findById(new KernelIds.BatchId(batchId))
        .orElseThrow(() -> new BusinessException(KernelError.BATCH_NOT_FOUND));
  }

  private void runPipeline(
      ApplyOrder order,
      ProcessRule rule,
      String actorId,
      ProcessStepHandler.TriggerMode initialMode,
      Map<String, Object> initialInputs) {
    ProcessStepHandler.TriggerMode mode = initialMode;
    Map<String, Object> inputs = initialInputs;
    int hops = 0;

    while (!order.status().isTerminal()) {
      if (++hops > MAX_AUTO_CHAIN_STEPS) {
        throw new IllegalStateException("流程步骤自动流转超过最大跳数限制: applyId=" + order.id().value());
      }

      String stepCode = order.currentStepCode();
      log.info(
          "执行流程步骤: applyId={}, stepIndex={}, stepCode={}, triggerMode={}",
          order.id().value(),
          order.currentStepIndex() + 1 + "/" + order.configuredSteps().size(),
          stepCode,
          mode);

      ProcessStepHandler handler = handlerRegistry.get(stepCode);
      if (handler == null) {
        throw new IllegalStateException("未找到步骤编码对应的 SPI 处理器: stepCode=" + stepCode);
      }

      ProcessStepHandler.StepContext ctx =
          new ProcessStepHandler.StepContext(order, rule, actorId, mode, inputs);
      ProcessStepHandler.StepOutcome outcome = handler.execute(ctx);

      switch (outcome) {
        case ProcessStepHandler.StepOutcome.Proceed p -> {
          if (order.status().isTerminal()) {
            order.mergeAttributes(p.outputs());
            return;
          }
          boolean hasNext = order.completeCurrentStepAndAdvance(p.outputs(), actorId);
          if (!hasNext) {
            return;
          }
          mode = ProcessStepHandler.TriggerMode.AUTO_ENTER;
          inputs = Map.of();
        }
        case ProcessStepHandler.StepOutcome.SuspendForHuman h -> {
          order.suspendForHuman(h.action(), h.outputs(), actorId);
          return;
        }
        case ProcessStepHandler.StepOutcome.SuspendForAsync a -> {
          order.suspendForAsync(a.expectedEventType(), a.outputs(), actorId);
          return;
        }
        case ProcessStepHandler.StepOutcome.Block b -> {
          order.blockAtCurrentStep(b.blockerMessages(), b.errorFileId(), actorId);
          return;
        }
        case ProcessStepHandler.StepOutcome.RollbackToStep r -> {
          order.rollbackToStepIndex(r.targetStepIndex(), actorId, r.reason());
          if (r.outputs() != null && !r.outputs().isEmpty()) {
            order.mergeAttributes(r.outputs());
          }
          mode = ProcessStepHandler.TriggerMode.ROLLBACK_LANDED;
          inputs = Map.of();
        }
      }
    }
  }

  private void publishAllEvents(AggregateRoot<?> aggregate) {
    List<DomainEvent> events = aggregate.domainEvents();
    if (events.isEmpty()) {
      return;
    }
    outboxEventPublisher.publishAll(events);
    for (DomainEvent event : events) {
      springEventPublisher.publishEvent(event);
    }
  }

  private ProcessProfile resolveProfile(ApplyOrder order) {
    return profileRepository.resolve(
        order.bizType(),
        order.customerCode(),
        order.productCode(),
        order.planCode(),
        order.operationMode(),
        order.accountManagerCode());
  }

  private ApplyOrder loadApply(String applyId) {
    return applyRepository
        .findById(new KernelIds.ApplyId(applyId))
        .orElseThrow(() -> new BusinessException(KernelError.APPLY_NOT_FOUND));
  }

  private ProcessSnapshot toSnapshot(ApplyOrder order, ProcessProfile profile) {
    Map<String, Object> safeAttrs = new LinkedHashMap<>(order.attributes());
    return new ProcessSnapshot(
        order.id().value(),
        order.batchId(),
        order.bizType(),
        order.planCode(),
        order.configuredSteps(),
        order.currentStepIndex(),
        order.currentStepCode(),
        order.status(),
        order.pendingAction(),
        order.waitingEventType(),
        order.acceptanceNo(),
        safeAttrs,
        order.trails(),
        stepUiSchemaPort != null
            ? stepUiSchemaPort.resolveUiSchema(
            order.bizType(), order.currentStepCode(), order.customerCode(),
            order.productCode(), order.planCode(), order.operationMode() != null ? order.operationMode().name() : null,
            order.accountManagerCode(), profile.uiSchema())
            : profile.uiSchema());
  }

  /**
   * 优先绑定到当前 HTTP 请求剩余生命周期（使 Controller 后续日志与响应阶段均保留主业务 ID）；
   * 若当前不在 Web 请求线程（如单元测试、MQ 消费、定时任务），自动降级为显式 callWith 作用域。
   */
  private <ID extends com.alpha.core.types.Identifier<String>, T> T executeBoundToRequestOrScope(
      ID businessId, java.util.function.Supplier<T> action) {
    try {
      businessIdContext.bindToRequest(businessId);
      return action.get();
    } catch (IllegalStateException notInWebRequest) {
      return businessIdContext.callWith(businessId, action);
    }
  }
}
