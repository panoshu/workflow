package com.alpha.kernel;

import com.alpha.core.web.api.ApiResult;
import com.alpha.file.api.client.FileServiceClient;
import com.alpha.file.api.dto.FileDtos;
import com.alpha.kernel.application.service.ProcessEngineService;
import com.alpha.kernel.application.service.ProcessSnapshot;
import com.alpha.kernel.application.step.*;
import com.alpha.kernel.domain.model.ApplyOrder;
import com.alpha.kernel.domain.model.BusinessBatch;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.StepExecutionModels;
import com.alpha.kernel.domain.port.KernelPorts;
import com.alpha.kernel.domain.spi.ProcessStepHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@DisplayName("SPI 轻量化业务流程编排引擎全链路集成测试（含智能回退、审批作废重提与批次统计联动）")
class AnnuityKernelIntegrationTest {

  private static final org.slf4j.Logger log =
      org.slf4j.LoggerFactory.getLogger(AnnuityKernelIntegrationTest.class);

  @Autowired
  ProcessEngineService engineService;
  @Autowired
  com.alpha.core.observability.api.BusinessIdContext businessIdContext;
  @Autowired
  JdbcClient jdbcClient;
  @MockitoBean
  FileServiceClient fileServiceClient;

  @MockitoBean(name = "kernelFileRestClient")
  org.springframework.web.client.RestClient kernelFileRestClient;

  @Test
  void shouldOrchestrateSpiStepsSmartRollbackApprovalCancelAndBatchAutoCompletion() {
    when(fileServiceClient.generateFromTemplate(any()))
        .thenReturn(
            ApiResult.success(
                new FileDtos.FileGenerateResponse("receipt-f-1", "receipt.pdf", 1024L)));

    // 1. 创建业务批次
    BusinessBatch batch =
        engineService.createBatch(
            "ANNUITY_ENROLL",
            "000234",
            "PROD-COLL-1",
            "PLAN-A",
            KernelEnums.OperationMode.TRUSTEE_AND_ACCOUNT_MANAGER,
            "AM-01",
            "op-1");
    try (var batchScope = businessIdContext.openScope(batch.id().value())) {
      log.info("测试校验批次创建完成: batchId={}", batch.id().value());

      // 2. 拆单启动两个子申请单
      List<ProcessSnapshot> started =
          engineService.startAppliesFromSplits(
              batch.id().value(),
              Map.of(
                  "PLAN-A",
                  Map.of("hasErrors", true, "errorReportFileId", "err-excel-1", "errorCount", 2),
                  "PLAN-B",
                  Map.of("parsedDataFileId", "ndjson-b")));
      assertThat(started).hasSize(2);
      log.info("测试校验拆单启动完成: applyIds={}", started.stream().map(ProcessSnapshot::applyId).toList());

      ProcessSnapshot snapA =
          started.stream().filter(s -> "PLAN-A".equals(s.planCode())).findFirst().orElseThrow();
      ProcessSnapshot snapB =
          started.stream().filter(s -> "PLAN-B".equals(s.planCode())).findFirst().orElseThrow();

      String applyA = snapA.applyId();
      String applyB = snapB.applyId();

      // 3. 验证智能回退（PREV）：PLAN-B 当前停在 EXTERNAL_VALIDATE（前一步是纯自动步骤 CUSTOM_RISK_CHECK）
      // 点击“上一步”应自动穿透 CUSTOM_RISK_CHECK，直达人工交互步骤 FORM_PARSE
      assertThat(snapB.currentStepCode()).isEqualTo(ExternalValidateStepHandler.STEP_CODE);
      ProcessSnapshot rolledBackB =
          engineService.advance(
              applyB, KernelEnums.TransitionDirection.PREV, Map.of("reason", "重新核对上传表格"), "op-1");
      assertThat(rolledBackB.currentStepCode()).isEqualTo(FormParseStepHandler.STEP_CODE);

      // 4. 推进 PLAN-A：修正表单 -> 确认警告 -> 上传材料 -> 进入两级审批
      snapA =
          engineService.advance(
              applyA,
              KernelEnums.TransitionDirection.NEXT,
              Map.of("hasErrors", false, "parsedDataFileId", "ndjson-a-v2"),
              "op-1");
      assertThat(snapA.currentStepCode()).isEqualTo(ExternalValidateStepHandler.STEP_CODE);

      snapA =
          engineService.advance(
              applyA,
              KernelEnums.TransitionDirection.NEXT,
              Map.of("warningsConfirmed", true),
              "op-1");
      assertThat(snapA.currentStepCode()).isEqualTo(MaterialCollectStepHandler.STEP_CODE);

      snapA =
          engineService.advance(
              applyA,
              KernelEnums.TransitionDirection.NEXT,
              Map.of("materialFileIds", List.of("mat-zip-1")),
              "op-1");
      assertThat(snapA.currentStepCode()).isEqualTo(ApprovalStepHandler.STEP_CODE);

      // 5. 在审批节点点击“上一步”回退 -> 旧审批实例作废（CANCELLED），单据退回 MATERIAL_COLLECT
      snapA =
          engineService.advance(
              applyA,
              KernelEnums.TransitionDirection.PREV,
              Map.of("reason", "补充盖章材料"),
              "op-1");
      assertThat(snapA.currentStepCode()).isEqualTo(MaterialCollectStepHandler.STEP_CODE);

      // 重新提交材料 -> 创建第 2 条 PENDING 审批实例 -> 完成两级审批 -> 自动提交外部受理并写入一等字段 acceptanceNo
      engineService.advance(
          applyA,
          KernelEnums.TransitionDirection.NEXT,
          Map.of("materialFileIds", List.of("mat-zip-2")),
          "op-1");
      engineService.advance(
          applyA,
          KernelEnums.TransitionDirection.NEXT,
          Map.of("decision", "APPROVE", "comment", "同级复核通过"),
          "peer-op-2");
      snapA =
          engineService.advance(
              applyA,
              KernelEnums.TransitionDirection.NEXT,
              Map.of("decision", "APPROVE", "comment", "上级终审通过"),
              "supervisor-1");

      assertThat(snapA.currentStepCode()).isEqualTo(ExternalSubmitStepHandler.STEP_CODE);
      assertThat(snapA.status()).isEqualTo(StepExecutionModels.OrderLifecycleStatus.WAITING_ASYNC);
      assertThat(snapA.acceptanceNo()).isEqualTo("ACC-2026-0001");

      // 6. 外部异步办结唤醒 PLAN-A，同时将 PLAN-B 走完办结 -> 验证批次自动汇总统计并跃迁为 COMPLETED
      snapA =
          engineService.resumeByAsyncEvent(
              applyA,
              ExternalSubmitStepHandler.EVENT_EXTERNAL_COMPLETED,
              Map.of("externalResult", "SUCCESS"),
              "SYSTEM");
      assertThat(snapA.status()).isEqualTo(StepExecutionModels.OrderLifecycleStatus.COMPLETED);

      // 推进 PLAN-B 至完结
      engineService.advance(
          applyB,
          KernelEnums.TransitionDirection.NEXT,
          Map.of("hasErrors", false, "parsedDataFileId", "ndjson-b-v2"),
          "op-1");
      engineService.advance(
          applyB,
          KernelEnums.TransitionDirection.NEXT,
          Map.of("warningsConfirmed", true),
          "op-1");
      engineService.advance(
          applyB,
          KernelEnums.TransitionDirection.NEXT,
          Map.of("materialFileIds", List.of("mat-b-1")),
          "op-1");
      engineService.advance(
          applyB,
          KernelEnums.TransitionDirection.NEXT,
          Map.of("decision", "APPROVE", "comment", "同级通过"),
          "peer-op-2");
      engineService.advance(
          applyB,
          KernelEnums.TransitionDirection.NEXT,
          Map.of("decision", "APPROVE", "comment", "上级通过"),
          "supervisor-1");
      engineService.resumeByAsyncEvent(
          applyB,
          ExternalSubmitStepHandler.EVENT_EXTERNAL_COMPLETED,
          Map.of("externalResult", "SUCCESS"),
          "SYSTEM");

      BusinessBatch completedBatch = engineService.getBatch(batch.id().value());
      assertThat(completedBatch.status()).isEqualTo(KernelEnums.BatchStatus.COMPLETED);
      assertThat(completedBatch.completedApplyIds()).containsExactlyInAnyOrder(applyA, applyB);

      // 7. 验证 Outbox 领域事件完整记录全链路推进轨迹与批次完结事件
      List<String> batchEvents =
          jdbcClient
              .sql("SELECT event_type FROM domain_event_outbox WHERE business_id = :bid ORDER BY id")
              .param("bid", batch.id().value())
              .query(String.class)
              .list();
      assertThat(batchEvents)
          .contains("annuity.batch.created.v1", "annuity.batch.completed.v1");
    }
  }

  @SpringBootApplication
  static class TestApp {

    @Bean
    ProcessStepHandler customRiskCheckStepHandler() {
      return new ProcessStepHandler() {
        @Override
        public String stepCode() {
          return "CUSTOM_RISK_CHECK";
        }

        @Override
        public boolean isInteractive() {
          return false;
        }

        @Override
        public StepOutcome execute(StepContext context) {
          return StepOutcome.proceed(Map.of("riskChecked", true));
        }
      };
    }

    @Bean
    KernelPorts.ExternalBusinessPort externalBusinessPort() {
      return new KernelPorts.ExternalBusinessPort() {
        @Override
        public KernelPorts.ConflictCheckResult checkConflict(String bizType, String c, String p) {
          return new KernelPorts.ConflictCheckResult(true, null);
        }

        @Override
        public KernelPorts.ValidationOutcome validateBusiness(ApplyOrder order) {
          return new KernelPorts.ValidationOutcome(List.of(), List.of("员工张某存在历史待核实记录"));
        }

        @Override
        public List<String> queryRequiredMaterials(ApplyOrder order) {
          return List.of("PLAN_AUTH_LETTER");
        }

        @Override
        public String submitToExternal(ApplyOrder order) {
          return "ACC-2026-0001";
        }

        @Override
        public void archiveMaterials(String acceptanceNo, List<String> materialFileIds) {
        }
      };
    }

    @Bean
    KernelPorts.ApproverDirectoryPort approverDirectoryPort() {
      return (planScope, cust, prod, curPlan, specPlan, roleScope, roles, submitter) -> {
        if (roleScope == KernelEnums.RoleScopeType.SAME_ROLE_PEER) {
          return List.of("peer-op-2");
        }
        return List.of("supervisor-1");
      };
    }
  }
}
