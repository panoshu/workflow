package com.alpha.kernel.application.service;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.kernel.application.port.StepUiSchemaPort;
import com.alpha.kernel.application.profile.ProcessProfile;
import com.alpha.kernel.domain.model.*;
import com.alpha.kernel.domain.port.KernelPorts;
import com.alpha.kernel.domain.service.ProcessOrchestrationDomainService;
import com.alpha.kernel.domain.spi.ProcessStepHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Kernel 流程编排引擎纯单元测试（零外部基础设施依赖）")
class ProcessEngineServiceUnitTest {

  @Mock
  IdGenerator idGenerator;
  @Mock
  BusinessIdContext businessIdContext;
  @Mock
  DomainEventPublisher outboxPublisher;
  @Mock
  ApplicationEventPublisher springPublisher;
  @Mock
  KernelPorts.BusinessBatchRepository batchRepository;
  @Mock
  KernelPorts.ApplyOrderRepository applyRepository;
  @Mock
  KernelPorts.ApprovalInstanceRepository approvalRepository;
  @Mock
  KernelPorts.ExternalBusinessPort externalPort;
  @Mock
  ProcessProfile.Repository profileRepository;

  private AtomicBoolean rollbackCalled;
  private ProcessEngineService engine;

  @BeforeEach
  void setUp() {
    rollbackCalled = new AtomicBoolean(false);
    lenient()
        .when(
            businessIdContext.callWith(
                ArgumentMatchers.<KernelIds.ApplyId>any(),
                ArgumentMatchers.<Supplier<Object>>any()))
        .thenAnswer(inv -> inv.<Supplier<Object>>getArgument(1).get());

    // 步骤 1：纯自动后台步骤（isInteractive=false）
    ProcessStepHandler autoStep = new ProcessStepHandler() {
      @Override
      public String stepCode() {
        return "AUTO_PARSE";
      }

      @Override
      public boolean isInteractive() {
        return false;
      }

      @Override
      public StepOutcome execute(StepContext ctx) {
        return StepOutcome.proceed(Map.of("parsed", true));
      }
    };

    // 步骤 2：人工上传材料步骤（支持回退补偿）
    ProcessStepHandler materialStep = new ProcessStepHandler() {
      @Override
      public String stepCode() {
        return "MATERIAL_COLLECT";
      }

      @Override
      public StepOutcome execute(StepContext ctx) {
        if (ctx.triggerMode() == TriggerMode.HUMAN_ADVANCE
            && ctx.inputs().containsKey("materialFileIds")) {
          return StepOutcome.proceed(Map.of("materialFileIds", ctx.inputs().get("materialFileIds")));
        }
        return StepOutcome.suspendForHuman(
            StepExecutionModels.HumanActionSpec.of(
                "UPLOAD_MATERIALS", "请上传材料", "请补充证明材料后提交"));
      }

      @Override
      public void onRollback(StepContext ctx) {
        rollbackCalled.set(true);
      }
    };

    // 步骤 3：人工确认提交步骤
    ProcessStepHandler confirmStep = new ProcessStepHandler() {
      @Override
      public String stepCode() {
        return "CONFIRM_SUBMIT";
      }

      @Override
      public StepOutcome execute(StepContext ctx) {
        if (ctx.triggerMode() == TriggerMode.HUMAN_ADVANCE
            && Boolean.TRUE.equals(ctx.inputs().get("confirmed"))) {
          ctx.order().assignAcceptanceNo("ACC-2026-001");
          return StepOutcome.proceed(Map.of());
        }
        return StepOutcome.suspendForHuman(
            StepExecutionModels.HumanActionSpec.of(
                "CONFIRM_PREVIEW", "请核对后提交", "请确认申请信息无误"));
      }
    };

    engine = new ProcessEngineService(
        idGenerator, businessIdContext, outboxPublisher, springPublisher,
        batchRepository, applyRepository, approvalRepository, externalPort,
        profileRepository, new ProcessOrchestrationDomainService(),
        List.of(autoStep, materialStep, confirmStep));
  }

  @Test
  void shouldRejectBatchCreationWhenInTransitConflictExists() {
    when(applyRepository.existsInTransitConflict("ANNUITY_ENROLL", "PLAN-ST-1")).thenReturn(true);

    assertThatThrownBy(() -> engine.createBatch(
        "ANNUITY_ENROLL", "000234", "PROD-1", "PLAN-ST-1",
        KernelEnums.OperationMode.SINGLE_TRUSTEE, "ABC", "u-op-1"))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void shouldAutoChainAdvanceRollbackAndCompleteWithDynamicUiSchema() {
    BusinessBatch batch = BusinessBatch.create(
        new KernelIds.BatchId("B-1"), "ANNUITY_ENROLL", "000234", "PROD-1", "PLAN-ST-1",
        KernelEnums.OperationMode.SINGLE_TRUSTEE, "ABC", "u-op-1");
    when(batchRepository.findById(new KernelIds.BatchId("B-1"))).thenReturn(Optional.of(batch));
    when(idGenerator.nextId(KernelIds.ApplyId.class)).thenReturn(new KernelIds.ApplyId("A-1"));

    AtomicReference<ApplyOrder> savedOrder = new AtomicReference<>();
    doAnswer(inv -> {
      ApplyOrder order = inv.getArgument(0);
      savedOrder.set(order);
      return null;
    }).when(applyRepository).save(any());
    when(applyRepository.findById(new KernelIds.ApplyId("A-1")))
        .thenAnswer(inv -> Optional.ofNullable(savedOrder.get()));

    ProcessProfile profile = new ProcessProfile(
        "ANNUITY_ENROLL:DEFAULT", "ANNUITY_ENROLL", "*", "*", "*", null, "*",
        List.of("AUTO_PARSE", "MATERIAL_COLLECT", "CONFIRM_SUBMIT"),
        "tpl-1", new ProcessProfile.ApprovalConfig(false, List.of()), Map.of("base", "1"));
    when(profileRepository.resolve(any(), any(), any(), eq("PLAN-ST-1"), any(), any())).thenReturn(profile);

    // 注入动态 UI Schema 解析器验证快照整合
    StepUiSchemaPort uiPort = (biz, step, cust, prod, plan, mode, am, base) ->
        Map.of("step", step, "planCode", plan, "tips", "动态提示");
    engine.setStepUiSchemaPort(uiPort);

    // 1. 启动拆单 -> 自动越过 AUTO_PARSE 并停驻在 MATERIAL_COLLECT
    List<ProcessSnapshot> snaps = engine.startAppliesFromSplits("B-1", Map.of("PLAN-ST-1", Map.of("rows", 3)));
    assertThat(snaps).hasSize(1);
    ProcessSnapshot s1 = snaps.get(0);
    assertThat(s1.currentStepCode()).isEqualTo("MATERIAL_COLLECT");
    assertThat(s1.status()).isEqualTo(StepExecutionModels.OrderLifecycleStatus.WAITING_HUMAN);
    assertThat(s1.uiSchema()).containsEntry("tips", "动态提示");

    // 2. 推进到 CONFIRM_SUBMIT
    ProcessSnapshot s2 = engine.advance(
        "A-1", KernelEnums.TransitionDirection.NEXT, Map.of("materialFileIds", List.of("F-99")), "u-op-1");
    assertThat(s2.currentStepCode()).isEqualTo("CONFIRM_SUBMIT");
    assertThat(s2.attributes()).containsKey("materialFileIds");

    // 3. 回退上一步 -> 智能定位回 MATERIAL_COLLECT，并触发回退补偿钩子
    ProcessSnapshot sBack = engine.advance(
        "A-1", KernelEnums.TransitionDirection.PREV, Map.of("reason", "重传附件"), "u-op-1");
    assertThat(sBack.currentStepCode()).isEqualTo("MATERIAL_COLLECT");
    assertThat(rollbackCalled.get()).isTrue();

    // 4. 再次推进到 CONFIRM_SUBMIT 并最终完成受理
    engine.advance("A-1", KernelEnums.TransitionDirection.NEXT, Map.of("materialFileIds", List.of("F-100")), "u-op-1");
    ProcessSnapshot sDone = engine.advance(
        "A-1", KernelEnums.TransitionDirection.NEXT, Map.of("confirmed", true), "u-op-1");
    assertThat(sDone.status()).isEqualTo(StepExecutionModels.OrderLifecycleStatus.COMPLETED);
    assertThat(sDone.acceptanceNo()).isEqualTo("ACC-2026-001");
  }
}
