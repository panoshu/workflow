package com.alpha.kernel.application.approval;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.exception.DomainException;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.kernel.application.profile.ProcessProfile;
import com.alpha.kernel.application.service.ProcessEngineService;
import com.alpha.kernel.application.service.ProcessSnapshot;
import com.alpha.kernel.application.step.ApprovalStepHandler;
import com.alpha.kernel.domain.event.KernelEvents;
import com.alpha.kernel.domain.model.*;
import com.alpha.kernel.domain.port.KernelPorts;
import com.alpha.kernel.domain.service.ProcessOrchestrationDomainService;
import com.alpha.kernel.domain.spi.ProcessStepHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

class ApprovalFlowEvolutionTest {

  private final List<DomainEvent> publishedEvents = new ArrayList<>();
  private final Map<String, ApplyOrder> applyStore = new LinkedHashMap<>();
  private final Map<String, List<ApprovalInstance>> approvalStore = new LinkedHashMap<>();
  private final Map<String, KernelPorts.OrgHierarchyPort.OrgNode> orgTree = new LinkedHashMap<>();
  // key = orgId + "|" + roleCode -> set of userIds
  private final Map<String, Set<String>> userDirectory = new LinkedHashMap<>();

  private ProcessProfile activeProfile;
  private ProcessEngineService engineService;
  private ApprovalPathPreviewService previewService;
  private ApprovalGovernanceService governanceService;

  @BeforeEach
  void setUp() {
    publishedEvents.clear();
    applyStore.clear();
    approvalStore.clear();
    orgTree.clear();
    userDirectory.clear();

    // 组织树：ORG-HQ(1) -> ORG-GRP(2) -> ORG-BR(3) -> {ORG-SUB1(4), ORG-SUB2(4)}
    orgTree.put("ORG-HQ", new KernelPorts.OrgHierarchyPort.OrgNode("ORG-HQ", "总部", null, 1, List.of("P-HQ"), true));
    orgTree.put("ORG-GRP", new KernelPorts.OrgHierarchyPort.OrgNode("ORG-GRP", "集团", "ORG-HQ", 2, List.of("P-GRP"), false));
    orgTree.put("ORG-BR", new KernelPorts.OrgHierarchyPort.OrgNode("ORG-BR", "分公司", "ORG-GRP", 3, List.of("P-BR"), false));
    orgTree.put("ORG-SUB1", new KernelPorts.OrgHierarchyPort.OrgNode("ORG-SUB1", "北京子公司", "ORG-BR", 4, List.of("P-1"), false));
    orgTree.put("ORG-SUB2", new KernelPorts.OrgHierarchyPort.OrgNode("ORG-SUB2", "天津子公司", "ORG-BR", 4, List.of("P-2"), false));

    grantUser("ORG-SUB1", "OP", "u-submitter");
    grantUser("ORG-SUB1", "OP", "u-peer");
    grantUser("ORG-SUB1", "MGR", "u-sub1-mgr");
    grantUser("ORG-SUB2", "MGR", "u-sub2-mgr");
    grantUser("ORG-BR", "BR_AUDITOR", "u-br-auditor");
    grantUser("ORG-GRP", "GRP_AUDITOR", "u-grp-auditor");
    grantUser("ORG-HQ", "HQ_AUDITOR", "u-hq-auditor");
    // 跨级同一人：u-dual 同时拥有分公司审核与总部审核角色
    grantUser("ORG-BR", "BR_AUDITOR", "u-dual");
    grantUser("ORG-HQ", "HQ_AUDITOR", "u-dual");

    KernelPorts.OrgHierarchyPort orgPort = new KernelPorts.OrgHierarchyPort() {
      @Override
      public Optional<OrgNode> findOrgNode(String orgId) {
        return Optional.ofNullable(orgTree.get(orgId));
      }

      @Override
      public List<OrgNode> listDirectSiblings(String orgId) {
        OrgNode self = orgTree.get(orgId);
        if (self == null || self.parentOrgId() == null) {
          return List.of();
        }
        return orgTree.values().stream()
            .filter(n -> Objects.equals(self.parentOrgId(), n.parentOrgId()))
            .filter(n -> !Objects.equals(orgId, n.orgId()))
            .toList();
      }

      @Override
      public List<OrgNode> listAncestors(String orgId) {
        List<OrgNode> list = new ArrayList<>();
        OrgNode cur = orgTree.get(orgId);
        while (cur != null && cur.parentOrgId() != null) {
          OrgNode parent = orgTree.get(cur.parentOrgId());
          if (parent == null) {
            break;
          }
          list.add(parent);
          cur = parent;
        }
        return list;
      }

      @Override
      public Optional<OrgNode> findHqOrg() {
        return orgTree.values().stream().filter(OrgNode::hq).findFirst();
      }
    };

    KernelPorts.ApprovalUserQueryPort userQueryPort = new KernelPorts.ApprovalUserQueryPort() {
      @Override
      public boolean isUserEligible(ApprovalEligibilityQuery query, String userId) {
        return listCurrentEligibleUserIds(query).contains(userId);
      }

      @Override
      public List<String> listCurrentEligibleUserIds(ApprovalEligibilityQuery query) {
        Set<String> result = new LinkedHashSet<>();
        for (String orgId : query.targetOrgIds()) {
          for (String role : query.roleCodes()) {
            result.addAll(userDirectory.getOrDefault(orgId + "|" + role, Set.of()));
          }
        }
        if (query.excludedUserIds() != null) {
          query.excludedUserIds().forEach(result::remove);
        }
        return List.copyOf(result);
      }
    };

    ApprovalPathPlanner pathPlanner = new ApprovalPathPlanner(
        List.of(
            new CurrentOrgNodeResolver(),
            new SiblingOrgNodeResolver(orgPort),
            new AncestorUpwardNodeResolver(orgPort),
            new AncestorLevelNodeResolver(orgPort),
            new SpecificOrgNodeResolver(),
            new HqApprovalNodeResolver(orgPort)),
        orgPort,
        userQueryPort);

    AtomicInteger seq = new AtomicInteger(1);
    IdGenerator idGen = mock(IdGenerator.class);
    lenient().when(idGen.nextId(org.mockito.ArgumentMatchers.<Class<?>>any())).thenAnswer(inv -> {
      Class<?> idType = inv.getArgument(0);
      String id = "ID-" + seq.getAndIncrement();
      if (idType == KernelIds.BatchId.class) return new KernelIds.BatchId(id);
      if (idType == KernelIds.ApplyId.class) return new KernelIds.ApplyId(id);
      if (idType == KernelIds.ApprovalId.class) return new KernelIds.ApprovalId(id);
      throw new IllegalArgumentException("Unsupported ID type: " + idType);
    });

    DomainEventPublisher outboxPublisher = mock(DomainEventPublisher.class);
    lenient().doAnswer(inv -> {
      AggregateRoot<?> agg = inv.getArgument(0);
      publishedEvents.addAll(agg.domainEvents());
      return null;
    }).when(outboxPublisher).publishFrom(any());

    KernelPorts.BusinessBatchRepository batchRepo = new KernelPorts.BusinessBatchRepository() {
      private final Map<String, BusinessBatch> map = new HashMap<>();

      @Override
      public void save(BusinessBatch b) {
        map.put(b.id().value(), b);
      }

      @Override
      public Optional<BusinessBatch> findById(KernelIds.BatchId id) {
        return Optional.ofNullable(map.get(id.value()));
      }
    };

    KernelPorts.ApplyOrderRepository applyRepo = new KernelPorts.ApplyOrderRepository() {
      @Override
      public void save(ApplyOrder o) {
        applyStore.put(o.id().value(), o);
      }

      @Override
      public Optional<ApplyOrder> findById(KernelIds.ApplyId id) {
        return Optional.ofNullable(applyStore.get(id.value()));
      }

      @Override
      public List<ApplyOrder> findByBatchId(String bid) {
        return List.copyOf(applyStore.values());
      }

      @Override
      public boolean existsInTransitConflict(String bizType, String planCode) {
        return false;
      }
    };

    KernelPorts.ApprovalInstanceRepository approvalRepo = new KernelPorts.ApprovalInstanceRepository() {
      @Override
      public void save(ApprovalInstance inst) {
        List<ApprovalInstance> list = approvalStore.computeIfAbsent(inst.applyId(), _ -> new ArrayList<>());
        list.removeIf(existing -> existing.id().equals(inst.id()));
        list.add(inst);
      }

      @Override
      public Optional<ApprovalInstance> findPendingByApplyId(String applyId) {
        return approvalStore.getOrDefault(applyId, List.of()).stream()
            .filter(a -> a.status() == KernelEnums.ApprovalStatus.PENDING)
            .findFirst();
      }

      @Override
      public List<ApprovalInstance> findAllByApplyId(String applyId) {
        return List.copyOf(approvalStore.getOrDefault(applyId, List.of()));
      }
    };

    ApprovalStepHandler approvalHandler = new ApprovalStepHandler(
        idGen, outboxPublisher, approvalRepo, pathPlanner, userQueryPort);

    ProcessStepHandler materialHandler = new ProcessStepHandler() {
      @Override
      public String stepCode() {
        return "MATERIAL_COLLECT";
      }

      @Override
      public StepOutcome execute(StepContext ctx) {
        if (ctx.triggerMode() == TriggerMode.HUMAN_ADVANCE && ctx.inputs().containsKey("files")) {
          return StepOutcome.proceed(Map.of("files", ctx.inputs().get("files")));
        }
        return StepOutcome.suspendForHuman(
            new StepExecutionModels.HumanActionSpec("UPLOAD", "上传材料", "请上传材料", List.of(), null, Map.of()));
      }
    };

    ProcessStepHandler submitHandler = new ProcessStepHandler() {
      @Override
      public String stepCode() {
        return "SUBMIT_EXTERNAL";
      }

      @Override
      public boolean isInteractive() {
        return false;
      }

      @Override
      public boolean supportsRollback() {
        return false;
      }

      @Override
      public StepOutcome execute(StepContext ctx) {
        return StepOutcome.proceed(Map.of("submitted", true));
      }
    };

    KernelPorts.ExternalBusinessPort externalPort = mock(KernelPorts.ExternalBusinessPort.class);
    org.mockito.Mockito.when(externalPort.checkConflict(any(), any(), any()))
        .thenReturn(new KernelPorts.ConflictCheckResult(true, null));

    ProcessProfile.Repository profileRepo = (biz, cust, prod, plan, mode, mgr) -> activeProfile;
    ApplicationEventPublisher springEvents = mock(ApplicationEventPublisher.class);

    BusinessIdContext bizIdCtx = mock(BusinessIdContext.class);
    lenient().when(bizIdCtx.callWith(org.mockito.ArgumentMatchers.<KernelIds.ApplyId>any(), org.mockito.ArgumentMatchers.any()))
        .thenAnswer(inv -> inv.<java.util.function.Supplier<?>>getArgument(1).get());

    engineService = new ProcessEngineService(
        idGen,
        bizIdCtx,
        outboxPublisher,
        springEvents,
        batchRepo,
        applyRepo,
        approvalRepo,
        externalPort,
        profileRepo,
        new ProcessOrchestrationDomainService(),
        List.of(materialHandler, approvalHandler, submitHandler));

    previewService = new ApprovalPathPreviewService(profileRepo, pathPlanner, approvalRepo, userQueryPort);
    governanceService = new ApprovalGovernanceService(
        applyRepo, approvalRepo, profileRepo, pathPlanner, userQueryPort, outboxPublisher);
  }

  private void grantUser(String orgId, String role, String userId) {
    userDirectory.computeIfAbsent(orgId + "|" + role, k -> new LinkedHashSet<>()).add(userId);
  }

  private void revokeUser(String orgId, String role, String userId) {
    userDirectory.getOrDefault(orgId + "|" + role, Set.of()).remove(userId);
  }

  private String startTestApply(String operatorId) {
    BusinessBatch batch = engineService.createBatch(
        "ENROLL", "ORG-SUB1", "PROD-1", "P-1",
        KernelEnums.OperationMode.SINGLE_TRUSTEE, null, operatorId);
    List<ProcessSnapshot> snaps = engineService.startAppliesFromSplits(
        batch.id().value(), Map.of("P-1", Map.of()));
    return snaps.getFirst().applyId();
  }

  private ProcessProfile buildProfile(List<ProcessProfile.ApprovalNodeRule> nodes, String returnStep) {
    return new ProcessProfile(
        "test-profile",
        "ENROLL",
        "ORG-SUB1",
        "PROD-1",
        "P-1",
        KernelEnums.OperationMode.SINGLE_TRUSTEE,
        null,
        List.of("MATERIAL_COLLECT", "APPROVAL", "SUBMIT_EXTERNAL"),
        "tpl-1",
        new ProcessProfile.ApprovalConfig(true, nodes, returnStep),
        Map.of());
  }

  @Test
  void shouldSupportAllNodeTypesSiblingOrSignDynamicEligibilityAndCrossLevelManualConfirm() {
    activeProfile = buildProfile(List.of(
        new ProcessProfile.ApprovalNodeRule(
            1, "同机构互审", KernelEnums.TargetScopeType.CURRENT_ORG, null,
            null, null, null, null, KernelEnums.RoleScopeType.SAME_ROLE_PEER,
            List.of("OP"), true, KernelEnums.ApprovalSignMode.ANY, KernelEnums.EmptyApproverPolicy.BLOCK_AND_ALERT),
        new ProcessProfile.ApprovalNodeRule(
            2, "同级兄弟机构复核", KernelEnums.TargetScopeType.SIBLING_ORG, null,
            null, null, null, null, KernelEnums.RoleScopeType.SPECIFIED_ROLE,
            List.of("MGR"), false, KernelEnums.ApprovalSignMode.ANY, KernelEnums.EmptyApproverPolicy.BLOCK_AND_ALERT),
        new ProcessProfile.ApprovalNodeRule(
            3, "上级指定分公司", KernelEnums.TargetScopeType.ANCESTOR_LEVEL, null,
            null, null, 1, null, KernelEnums.RoleScopeType.SPECIFIED_ROLE,
            List.of("BR_AUDITOR"), false, KernelEnums.ApprovalSignMode.ANY, KernelEnums.EmptyApproverPolicy.BLOCK_AND_ALERT),
        new ProcessProfile.ApprovalNodeRule(
            4, "总部终审", KernelEnums.TargetScopeType.HQ_APPROVAL, null,
            null, null, null, null, KernelEnums.RoleScopeType.SPECIFIED_ROLE,
            List.of("HQ_AUDITOR"), false, KernelEnums.ApprovalSignMode.ANY, KernelEnums.EmptyApproverPolicy.BLOCK_AND_ALERT)
    ), "MATERIAL_COLLECT");

    // 1. 发起前路径预览
    ApprovalPathPreviewService.ApprovalPathView preview = previewService.previewBeforeSubmit(
        new ApprovalPathPreviewService.PreviewRequest(
            "ENROLL", "ORG-SUB1", "PROD-1", "P-1",
            KernelEnums.OperationMode.SINGLE_TRUSTEE, null, "u-submitter"));
    assertThat(preview.nodes()).hasSize(4);
    assertThat(preview.nodes().get(0).currentEligibleUsers()).containsExactly("u-peer"); // 已排除发起人 u-submitter
    assertThat(preview.nodes().get(1).targetOrgIds()).containsExactly("ORG-SUB2");
    assertThat(preview.nodes().get(1).signMode()).isEqualTo("ANY");

    // 2. 启动流程并推进材料收集 -> 进入审批第 1 级
    String applyId = startTestApply("u-submitter");
    engineService.advance(applyId, KernelEnums.TransitionDirection.NEXT, Map.of("files", List.of("f1")), "u-submitter");
    assertThat(applyStore.get(applyId).currentStepCode()).isEqualTo("APPROVAL");

    // 3. 验证动态人员变化：在途期间新入职 u-new-peer 并离职 u-peer，新人立即可审批，离职人员立即失效
    grantUser("ORG-SUB1", "OP", "u-new-peer");
    revokeUser("ORG-SUB1", "OP", "u-peer");
    assertThatThrownBy(() -> engineService.advance(
        applyId, KernelEnums.TransitionDirection.NEXT, Map.of("decision", "APPROVE"), "u-peer"))
        .isInstanceOf(DomainException.class);
    engineService.advance(applyId, KernelEnums.TransitionDirection.NEXT, Map.of("decision", "APPROVE", "comment", "新人互审通过"), "u-new-peer");

    // 4. 第 2 级：同级平行兄弟机构（ORG-SUB2）或签通过
    engineService.advance(applyId, KernelEnums.TransitionDirection.NEXT, Map.of("decision", "APPROVE"), "u-sub2-mgr");

    // 5. 验证跨级同一人（u-dual 同时在 ORG-BR 与 ORG-HQ）每级都需人工确认，绝不自动跳过
    ProcessSnapshot afterNode3 = engineService.advance(
        applyId, KernelEnums.TransitionDirection.NEXT, Map.of("decision", "APPROVE", "comment", "分公司通过"), "u-dual");
    assertThat(afterNode3.status()).isEqualTo(StepExecutionModels.OrderLifecycleStatus.WAITING_HUMAN);
    assertThat(afterNode3.currentStepCode()).isEqualTo("APPROVAL");

    ApprovalPathPreviewService.ApprovalPathView runtime = previewService.getRuntimePathView(applyId);
    assertThat(runtime.currentNodeIndex()).isEqualTo(3);
    assertThat(runtime.nodes().get(2).status()).isEqualTo("PASSED");
    assertThat(runtime.nodes().get(3).status()).isEqualTo("IN_PROGRESS");

    ProcessSnapshot afterNode4 = engineService.advance(
        applyId, KernelEnums.TransitionDirection.NEXT, Map.of("decision", "APPROVE", "comment", "总部通过"), "u-dual");
    assertThat(afterNode4.status()).isEqualTo(StepExecutionModels.OrderLifecycleStatus.COMPLETED);
  }

  @Test
  void shouldSupportBothRejectTerminateAndReturnToApplicantResubmit() {
    activeProfile = buildProfile(List.of(
        new ProcessProfile.ApprovalNodeRule(
            1, "本机构管理审批", KernelEnums.TargetScopeType.CURRENT_ORG, null,
            null, null, null, null, KernelEnums.RoleScopeType.SPECIFIED_ROLE,
            List.of("MGR"), false, KernelEnums.ApprovalSignMode.ANY, KernelEnums.EmptyApproverPolicy.BLOCK_AND_ALERT)
    ), "MATERIAL_COLLECT");

    // Case A: 退回申请人修改后重提
    String retId = startTestApply("u-submitter");
    engineService.advance(retId, KernelEnums.TransitionDirection.NEXT, Map.of("files", List.of("v1")), "u-submitter");

    ProcessSnapshot returned = engineService.advance(
        retId, KernelEnums.TransitionDirection.NEXT,
        Map.of("decision", "RETURN_TO_APPLICANT", "comment", "材料模糊请重传"), "u-sub1-mgr");
    assertThat(returned.currentStepCode()).isEqualTo("MATERIAL_COLLECT");
    assertThat(returned.status()).isEqualTo(StepExecutionModels.OrderLifecycleStatus.WAITING_HUMAN);
    assertThat(previewService.getRuntimePathView(retId).status()).isEqualTo("RETURNED");

    // 申请人重新上传材料 -> 生成新审批实例 -> 通过
    engineService.advance(retId, KernelEnums.TransitionDirection.NEXT, Map.of("files", List.of("v2")), "u-submitter");
    ProcessSnapshot completed = engineService.advance(
        retId, KernelEnums.TransitionDirection.NEXT, Map.of("decision", "APPROVE"), "u-sub1-mgr");
    assertThat(completed.status()).isEqualTo(StepExecutionModels.OrderLifecycleStatus.COMPLETED);

    // Case B: 驳回终止单据
    String termId = startTestApply("u-submitter");
    engineService.advance(termId, KernelEnums.TransitionDirection.NEXT, Map.of("files", List.of("v1")), "u-submitter");

    ProcessSnapshot rejected = engineService.advance(
        termId, KernelEnums.TransitionDirection.NEXT,
        Map.of("decision", "REJECT_TERMINATE", "comment", "不符合业务政策"), "u-sub1-mgr");
    assertThat(rejected.status()).isEqualTo(StepExecutionModels.OrderLifecycleStatus.REJECTED);
  }

  @Test
  void shouldSolidifyInTransitPathAndAllowHqExplicitRerouteWithAudit() {
    // 逐级向上审批：ORG-BR -> ORG-GRP -> ORG-HQ
    activeProfile = buildProfile(List.of(
        new ProcessProfile.ApprovalNodeRule(
            1, "本机构管理审批", KernelEnums.TargetScopeType.CURRENT_ORG, null,
            null, null, null, null, KernelEnums.RoleScopeType.SPECIFIED_ROLE,
            List.of("MGR"), false, KernelEnums.ApprovalSignMode.ANY, KernelEnums.EmptyApproverPolicy.BLOCK_AND_ALERT),
        new ProcessProfile.ApprovalNodeRule(
            2, "上级逐级审批", KernelEnums.TargetScopeType.ANCESTOR_UPWARD, null,
            null, null, 2, null, KernelEnums.RoleScopeType.SPECIFIED_ROLE,
            List.of("BR_AUDITOR", "GRP_AUDITOR", "HQ_AUDITOR"), false, KernelEnums.ApprovalSignMode.ANY, KernelEnums.EmptyApproverPolicy.BLOCK_AND_ALERT)
    ), "MATERIAL_COLLECT");

    String rerouteId = startTestApply("u-submitter");
    engineService.advance(rerouteId, KernelEnums.TransitionDirection.NEXT, Map.of("files", List.of("f1")), "u-submitter");
    // 第1级通过，当前停在 ORG-BR
    engineService.advance(rerouteId, KernelEnums.TransitionDirection.NEXT, Map.of("decision", "APPROVE"), "u-sub1-mgr");

    // 外部组织机构发生划转：ORG-SUB1 的上级改为 ORG-GRP（跳过 ORG-BR）
    orgTree.put("ORG-SUB1", new KernelPorts.OrgHierarchyPort.OrgNode("ORG-SUB1", "北京子公司", "ORG-GRP", 3, List.of("P-1"), false));

    // 在途单据路径已固化，仍然指向 ORG-BR（不会受外部变动 silently 破坏审计链）
    ApprovalPathPreviewService.ApprovalPathView beforeReroute = previewService.getRuntimePathView(rerouteId);
    assertThat(beforeReroute.nodes().get(1).targetOrgIds()).containsExactly("ORG-BR");

    // 总部管理员显式触发在途路径重算
    ApprovalPathPreviewService.ApprovalPathView afterReroute =
        governanceService.rerouteInTransitApproval(rerouteId, "u-hq-admin", "机构划转调整审批链");
    assertThat(afterReroute.nodes().get(0).status()).isEqualTo("PASSED");
    assertThat(afterReroute.nodes().get(1).targetOrgIds()).containsExactly("ORG-GRP");
    assertThat(publishedEvents.stream().anyMatch(e -> e instanceof KernelEvents.ApprovalReroutedEvent)).isTrue();
  }
}
