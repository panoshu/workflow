package com.alpha.auth.application.service;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpLogic;
import com.alpha.auth.api.dto.AuthDtos;
import com.alpha.auth.application.checkpoint.AgreementSignCheckpoint;
import com.alpha.auth.application.checkpoint.FaceVerificationCheckpoint;
import com.alpha.auth.application.strategy.EnterpriseUkeyMobileAuthenticator;
import com.alpha.auth.domain.model.AuthModels;
import com.alpha.auth.domain.model.CredentialAuthenticator;
import com.alpha.auth.domain.model.LoginCheckpoint;
import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.AuthSessionContext;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.auth.starter.StpChannelManager;
import com.alpha.core.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Auth 权限计算、企业UKEY校验、90天人脸与协议检查点纯单元测试（零外部依赖）")
class AuthPermissionCalculationTest {

  @Mock
  AuthContextAccessor authContext;
  @Mock
  AuthModels.AuthRepository repo;
  @Mock
  AuthModels.UkeyVerifierPort ukeyVerifier;
  @Mock
  AuthModels.FaceVerificationPort facePort;
  @Mock
  AuthModels.AuthEventPublisherPort eventPublisher;

  private AuthApplicationService authService;

  @BeforeEach
  void setUp() {
    authService = new AuthApplicationService(
        new StpChannelManager(), authContext, repo,
        List.of(), List.of(), eventPublisher, new ObjectMapper());
  }

  @Test
  void shouldComputeEligibleBizTypesByOperationModeAndAccountManager() {
    when(repo.findPlan("PLAN-ST-ABC")).thenReturn(
        new AuthModels.PlanMetadata("PLAN-ST-ABC", "单受托农行计划", "000234", "PROD-1", "SINGLE_TRUSTEE", "ABC"));
    when(repo.findAllPlanBizRules()).thenReturn(List.of(
        new AuthModels.PlanBizRule("R1", "OPERATION_MODE", "SINGLE_TRUSTEE", Set.of(), Set.of("ANNUITY_TRANSFER")),
        new AuthModels.PlanBizRule("R2", "ACCOUNT_MANAGER", "ABC", Set.of("ABC_REPORT"), Set.of())
    ));

    Set<String> eligible = authService.computePlanEligibleBizTypes("PLAN-ST-ABC");
    assertThat(eligible).containsExactlyInAnyOrder("ANNUITY_ENROLL", "ANNUITY_PAY", "ABC_REPORT");
    assertThat(eligible).doesNotContain("ANNUITY_TRANSFER");
  }

  @Test
  void shouldVerifyEnterpriseUkeyAndMobilePlanScope() {
    EnterpriseUkeyMobileAuthenticator authenticator = new EnterpriseUkeyMobileAuthenticator(repo, ukeyVerifier);
    when(ukeyVerifier.verifyEnterpriseUkey("ENT-UKEY:000234"))
        .thenReturn(new AuthModels.UkeyVerificationResult(true, "000234", "SN-1"));
    when(repo.findCustomerConfig("000234"))
        .thenReturn(new AuthModels.CustomerChannelConfig("000234", true, true, Set.of("ENTERPRISE_UKEY_MOBILE"), "v1.0", "u1", Instant.now()));

    AuthModels.SysUser user = new AuthModels.SysUser("u1", "op1", "123", ChannelType.INTERNET, "000234", "13800138000", true, Instant.now());
    when(repo.findUserByMobileAndChannel("13800138000", ChannelType.INTERNET)).thenReturn(user);
    when(repo.findDirectPlansForUser("u1")).thenReturn(List.of(
        new AuthModels.PlanMetadata("PLAN-1", "计划1", "000234", "PROD-1", "SINGLE_TRUSTEE", "ABC")));

    CredentialAuthenticator.AuthCommand cmd = new CredentialAuthenticator.AuthCommand(
        ChannelType.INTERNET, AuthModels.LoginMode.ENTERPRISE_UKEY_MOBILE,
        null, null, null, "ENT-UKEY:000234", "13800138000", null, true);

    assertThat(authenticator.authenticate(cmd).user().userId()).isEqualTo("u1");

    // 跨企业无权限时必须拦截
    when(repo.findDirectPlansForUser("u1")).thenReturn(List.of(
        new AuthModels.PlanMetadata("PLAN-OTHER", "他司计划", "000999", "PROD-1", "SINGLE_TRUSTEE", "ABC")));
    assertThatThrownBy(() -> authenticator.authenticate(cmd)).isInstanceOf(BusinessException.class);
  }

  @Test
  void shouldTriggerFaceVerifyAfter90DaysAndAgreementSignWhenOutdated() {
    FaceVerificationCheckpoint faceCp = new FaceVerificationCheckpoint(facePort, 90);
    AgreementSignCheckpoint agreeCp = new AgreementSignCheckpoint("v2.0");

    AuthModels.SysUser expiredUser = new AuthModels.SysUser(
        "u1", "op1", "123", ChannelType.INTERNET, "000234", "138", true,
        Instant.now().minus(95, ChronoUnit.DAYS));
    AuthModels.CustomerChannelConfig oldCfg = new AuthModels.CustomerChannelConfig(
        "000234", true, true, Set.of("SMS_PWD"), "v1.0", "u1", Instant.now());
    when(facePort.createFaceChallenge("u1", ChannelType.INTERNET))
        .thenReturn(new AuthModels.FaceChallenge("CH-1", "https://face/qr"));

    LoginCheckpoint.LoginGateContext ctx = new LoginCheckpoint.LoginGateContext(
        ChannelType.INTERNET, expiredUser, oldCfg, false, "PRE-1", Set.of());

    LoginCheckpoint.CheckpointResult faceRes = faceCp.evaluate(ctx);
    assertThat(faceRes.passed()).isFalse();
    assertThat(faceRes.challengeType()).isEqualTo("FACE_VERIFY");

    LoginCheckpoint.CheckpointResult agreeRes = agreeCp.evaluate(ctx);
    assertThat(agreeRes.passed()).isFalse();
    assertThat(agreeRes.challengeType()).isEqualTo("SIGN_AGREEMENT");

    // 刚做完人脸 + 签完 v2.0 协议后均放行
    AuthModels.SysUser freshUser = new AuthModels.SysUser(
        "u1", "op1", "123", ChannelType.INTERNET, "000234", "138", true, Instant.now());
    AuthModels.CustomerChannelConfig freshCfg = new AuthModels.CustomerChannelConfig(
        "000234", true, true, Set.of("SMS_PWD"), "v2.0", "u1", Instant.now());
    LoginCheckpoint.LoginGateContext freshCtx = new LoginCheckpoint.LoginGateContext(
        ChannelType.INTERNET, freshUser, freshCfg, false, "PRE-1", Set.of());

    assertThat(faceCp.evaluate(freshCtx).passed()).isTrue();
    assertThat(agreeCp.evaluate(freshCtx).passed()).isTrue();
  }

  @Test
  void shouldOverrideCoarseOperationModeDenyWithFineGrainedPlanOverrideEvenWhenOutOfOrder() {
    when(repo.findPlan("PLAN-ST-VIP")).thenReturn(
        new AuthModels.PlanMetadata("PLAN-ST-VIP", "VIP单受托计划", "000999", "PROD-VIP", "SINGLE_TRUSTEE", "CCB"));
    // 故意把细粒度 PLAN_OVERRIDE 放在粗粒度 OPERATION_MODE 前面，验证融合器按维度优先级排序
    when(repo.findAllPlanBizRules()).thenReturn(List.of(
        new AuthModels.PlanBizRule("R-PLAN", "PLAN_OVERRIDE", "PLAN-ST-VIP", Set.of("ANNUITY_TRANSFER"), Set.of()),
        new AuthModels.PlanBizRule("R-CUST", "CUSTOMER", "000999", Set.of("VIP_FAST_TRACK"), Set.of()),
        new AuthModels.PlanBizRule("R-MODE", "OPERATION_MODE", "SINGLE_TRUSTEE", Set.of(), Set.of("ANNUITY_TRANSFER"))
    ));

    Set<String> eligible = authService.computePlanEligibleBizTypes("PLAN-ST-VIP");
    assertThat(eligible).containsExactlyInAnyOrder(
        "ANNUITY_ENROLL", "ANNUITY_PAY", "VIP_FAST_TRACK", "ANNUITY_TRANSFER");
  }

  @Test
  void shouldEnforceHqRoleSeparationAndPersistPermsInTokenSession() {
    StpChannelManager channelManager = mock(StpChannelManager.class);
    StpLogic hqLogic = mock(StpLogic.class);
    SaSession tokenSession = mock(SaSession.class);
    when(channelManager.logic(ChannelType.HQ)).thenReturn(hqLogic);
    when(hqLogic.getTokenSession()).thenReturn(tokenSession);
    when(hqLogic.getTokenName()).thenReturn("X-Hq-Token");
    when(hqLogic.getTokenValue()).thenReturn("tk-hq-1");
    when(tokenSession.get(StpChannelManager.SESSION_KEY_CONTEXT)).thenReturn(
        new AuthSessionContext(ChannelType.HQ, "u-hq-auditor", "u-hq-auditor", null, null, List.of(), null));

    AuthApplicationService svc = new AuthApplicationService(
        channelManager, authContext, repo, List.of(), List.of(), eventPublisher, new ObjectMapper());

    when(repo.findAllPlans()).thenReturn(List.of(
        new AuthModels.PlanMetadata("PLAN-ST-1", "单受托测试计划", "000234", "PROD-1", "SINGLE_TRUSTEE", "ABC")));
    when(repo.findPlan("PLAN-ST-1")).thenReturn(
        new AuthModels.PlanMetadata("PLAN-ST-1", "单受托测试计划", "000234", "PROD-1", "SINGLE_TRUSTEE", "ABC"));
    when(repo.findAllPlanBizRules()).thenReturn(List.of());
    when(repo.findUserPermissionsOnPlan("u-hq-auditor", "PLAN-ST-1"))
        .thenReturn(Set.of("ANNUITY_ENROLL:VIEW", "ANNUITY_ENROLL:APPROVE"));
    when(repo.findUserPermissionsOnPlan("u-hq-auditor", "GLOBAL"))
        .thenReturn(Set.of("SYS:AUDIT:VIEW"));
    when(repo.findMenusByChannel(ChannelType.HQ)).thenReturn(List.of());

    AuthDtos.LoginResponse resp = svc.switchPlan(ChannelType.HQ, "PLAN-ST-1");
    assertThat(resp.permissions()).containsExactlyInAnyOrder(
        "ANNUITY_ENROLL:VIEW", "ANNUITY_ENROLL:APPROVE", "SYS:AUDIT:VIEW");
    // 总部复核岗不应再被无条件授予 :* 或 APPLY 权限
    assertThat(resp.permissions()).doesNotContain("ANNUITY_ENROLL:APPLY", "ANNUITY_ENROLL:*");
    verify(tokenSession).set(eq(StpChannelManager.SESSION_KEY_PERMISSIONS), any());
  }
}
