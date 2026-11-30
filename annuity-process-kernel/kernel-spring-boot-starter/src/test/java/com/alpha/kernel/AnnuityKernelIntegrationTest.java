package com.alpha.kernel;

import com.alpha.core.web.api.ApiResult;
import com.alpha.file.api.client.FileServiceClient;
import com.alpha.file.api.dto.FileDtos;
import com.alpha.kernel.application.service.AnnuityApplyCommandService;
import com.alpha.kernel.application.service.AnnuityApplyQueryService;
import com.alpha.kernel.application.service.AnnuityApprovalService;
import com.alpha.kernel.application.service.ProcessSnapshot;
import com.alpha.kernel.domain.model.ApplyOrder;
import com.alpha.kernel.domain.model.BusinessBatch;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.port.KernelPorts;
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
@DisplayName("企业年金 Kernel 全链路与两级审核集成测试（H2 + Outbox 事件审计）")
class AnnuityKernelIntegrationTest {

  @Autowired AnnuityApplyCommandService commandService;
  @Autowired AnnuityApprovalService approvalService;
  @Autowired AnnuityApplyQueryService queryService;
  @Autowired JdbcClient jdbcClient;
  @MockitoBean FileServiceClient fileServiceClient;

  @MockitoBean(name = "kernelFileRestClient")
  org.springframework.web.client.RestClient kernelFileRestClient;

  @Test
  void shouldCompleteFullLifecycleWithSplitAndTwoStepApprovalAndAuditEvents() {
    when(fileServiceClient.generateFromTemplate(any()))
        .thenReturn(
            ApiResult.success(
                new FileDtos.FileGenerateResponse("receipt-f-1", "receipt.pdf", 1024L)));

    // 1. 进入菜单检查冲突并创建批次
    BusinessBatch batch =
        commandService.enterMenuAndCreateBatch(
            "ANNUITY_ENROLL",
            "000234",
            "PROD-COLL-1",
            "PLAN-A",
            KernelEnums.OperationMode.TRUSTEE_AND_ACCOUNT_MANAGER,
            "AM-01",
            "op-1");

    // 2. 表单按计划拆分为 2 个申请单
    List<ApplyOrder> applies =
        commandService.createAppliesFromSplits(
            batch.id().value(), Map.of("PLAN-A", "ndjson-a", "PLAN-B", "ndjson-b"));
    assertThat(applies).hasSize(2);

    String applyA = applies.getFirst().id().value();

    // 3. 模拟表单解析报错 -> 下载错误文件 -> 修正重传
    ApplyOrder errOrder = commandService.markFormParseFailed(applyA, "err-excel-1", 2, "SYSTEM");
    assertThat(errOrder.status()).isEqualTo(KernelEnums.ApplyStatus.FORM_PARSE_FAILED);
    assertThat(queryService.getProcessSnapshot(applyA).nextHumanAction())
        .isEqualTo(KernelEnums.HumanActionType.DOWNLOAD_AND_FIX_FORM_ERRORS);
    commandService.reuploadParsedForm(applyA, "ndjson-a-v2", "op-1");

    // 4. 外部校验（触发提示规则）-> 用户确认 -> 绑定材料 -> 发起两级审核
    ApplyOrder validated = commandService.validateApply(applyA, "op-1");
    assertThat(validated.status()).isEqualTo(KernelEnums.ApplyStatus.CONFIRM_REQUIRED);

    commandService.confirmWarnings(applyA, "op-1");
    commandService.bindMaterials(applyA, List.of("mat-zip-1"), "op-1");
    ApplyOrder pending = approvalService.submitOrStartApproval(applyA, "op-1");
    assertThat(pending.status()).isEqualTo(KernelEnums.ApplyStatus.PENDING_APPROVAL);

    // 5. 节点1同级互审 -> 节点2上级角色审批通过 -> 自动提交外部受理并生成受理单
    approvalService.approveNode(applyA, "peer-op-2", "同意");
    ApplyOrder accepted = approvalService.approveNode(applyA, "supervisor-1", "复核通过");
    assertThat(accepted.status()).isEqualTo(KernelEnums.ApplyStatus.ACCEPTED);
    assertThat(accepted.acceptanceNo()).isEqualTo("ACC-2026-0001");
    assertThat(accepted.receiptFileId()).isEqualTo("receipt-f-1");

    // 6. 外部回调完结，解除在途阻塞
    ApplyOrder completed = approvalService.handleExternalCallback(applyA, "SUCCESS");
    assertThat(completed.status()).isEqualTo(KernelEnums.ApplyStatus.COMPLETED);

    // 7. 验证第二笔申请单通过统一入口 advance(NEXT / PREV) 驱动全流程（含回退上一步）
    String applyB = applies.get(1).id().value();
    ProcessSnapshot snap1 =
        commandService.advance(applyB, KernelEnums.TransitionDirection.NEXT, Map.of(), "op-1");
    assertThat(snap1.status()).isEqualTo(KernelEnums.ApplyStatus.CONFIRM_REQUIRED);

    ProcessSnapshot snap2 =
        commandService.advance(applyB, KernelEnums.TransitionDirection.NEXT, Map.of(), "op-1");
    assertThat(snap2.status()).isEqualTo(KernelEnums.ApplyStatus.MATERIALS_PENDING);

    ProcessSnapshot snap3 =
        commandService.advance(
            applyB,
            KernelEnums.TransitionDirection.NEXT,
            Map.of("materialFileIds", List.of("m-1")),
            "op-1");
    assertThat(snap3.status()).isEqualTo(KernelEnums.ApplyStatus.READY_TO_SUBMIT);

    // 预览页回退上一步 -> 自动回到 MATERIALS_PENDING
    ProcessSnapshot back =
        commandService.advance(
            applyB,
            KernelEnums.TransitionDirection.PREV,
            Map.of("reason", "补充材料"),
            "op-1");
    assertThat(back.status()).isEqualTo(KernelEnums.ApplyStatus.MATERIALS_PENDING);

    // 8. 验证全链路每一步均已产生 Outbox 领域事件
    List<String> eventTypes =
        jdbcClient
            .sql("SELECT event_type FROM domain_event_outbox WHERE business_id = :aid ORDER BY id")
            .param("aid", applyA)
            .query(String.class)
            .list();
    assertThat(eventTypes)
        .contains(
            "annuity.apply.created.v1",
            "annuity.apply.step.progressed.v1",
            "annuity.apply.warning.confirmed.v1",
            "annuity.apply.materials.bound.v1",
            "annuity.apply.accepted.v1",
            "annuity.apply.completed.v1");
  }

  @SpringBootApplication
  static class TestApp {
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
        public void archiveMaterials(String acceptanceNo, List<String> materialFileIds) {}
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
