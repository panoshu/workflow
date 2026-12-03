package com.alpha.auth.application.service;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.stp.StpLogic;
import com.alpha.auth.api.dto.AuthDtos;
import com.alpha.auth.application.strategy.QrCodeAuthenticator;
import com.alpha.auth.domain.model.AuthModels;
import com.alpha.auth.domain.model.CredentialAuthenticator;
import com.alpha.auth.domain.model.LoginCheckpoint;
import com.alpha.auth.domain.service.PlanBizRuleEvaluator;
import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.AuthSessionContext;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.auth.starter.StpChannelManager;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;

/**
 * 认证与权限应用服务（核心编排层）：
 * 1. 通过 CredentialAuthenticator 策略链支持多种登录凭据（短信密码、个人UKEY、企业UKEY+手机号、扫码登录）；
 * 2. 通过 LoginCheckpoint 检查点插槽链支持 90 天人脸识别、首次协议签署等前置合规拦截；
 * 3. 全程记录逐步操作轨迹（step_trace）、登录流水（auth_login_log）及权限变更流水（auth_change_audit_log），并发布领域事件。
 */
@Service
public class AuthApplicationService {

  private static final Logger log = LoggerFactory.getLogger(AuthApplicationService.class);
  private static final String PRE_AUTH_PREFIX = "auth:preauth:";
  private static final long PRE_AUTH_TTL_SEC = 600L;

  private final StpChannelManager channelManager;
  private final AuthContextAccessor authContext;
  private final AuthModels.AuthRepository repo;
  private final List<CredentialAuthenticator> authenticators;
  private final List<LoginCheckpoint> checkpoints;
  private final AuthModels.AuthEventPublisherPort eventPublisher;
  private final ObjectMapper objectMapper;
  private final Map<String, CredentialAuthenticator> authenticatorsByMode;
  private final PlanBizRuleEvaluator planBizRuleEvaluator = new PlanBizRuleEvaluator();
  private AuthModels.PasswordEncoderPort passwordEncoder;
  private LoginFailureLockService loginFailureLockService;
  private QrTicketService qrTicketService;
  private AuthModels.PreAuthSessionStorePort preAuthStore;

  public AuthApplicationService(
      StpChannelManager channelManager,
      AuthContextAccessor authContext,
      AuthModels.AuthRepository repo,
      List<CredentialAuthenticator> authenticators,
      List<LoginCheckpoint> checkpoints,
      AuthModels.AuthEventPublisherPort eventPublisher,
      ObjectMapper objectMapper) {
    this.channelManager = channelManager;
    this.authContext = authContext;
    this.repo = repo;
    this.authenticators = authenticators;
    this.checkpoints = checkpoints.stream()
        .sorted(Comparator.comparingInt(LoginCheckpoint::order))
        .toList();
    this.eventPublisher = eventPublisher;
    this.objectMapper = objectMapper;
    java.util.Map<String, CredentialAuthenticator> byMode = new java.util.LinkedHashMap<>();
    if (authenticators != null) {
      for (CredentialAuthenticator a : authenticators) {
        if (a.modeCode() != null && !a.modeCode().isBlank()) {
          byMode.put(a.modeCode().toUpperCase(), a);
        }
      }
    }
    this.authenticatorsByMode = java.util.Collections.unmodifiableMap(byMode);
  }

  private static boolean isCredentialFailureCode(String code) {
    return "AUTH_BAD_CRED".equals(code)
        || "AUTH_SMS_FAILED".equals(code)
        || "AUTH_UKEY_FAILED".equals(code)
        || "AUTH_ENT_UKEY_FAILED".equals(code)
        || "AUTH_UKEY_MOBILE_MISMATCH".equals(code);
  }

  private static void filterAndAddPermissions(Set<String> target, Set<String> rawPerms, Set<String> planBiz) {
    if (rawPerms == null) return;
    for (String p : rawPerms) {
      String bizPrefix = p.contains(":") ? p.substring(0, p.indexOf(':')) : p;
      if ("SYS".equals(bizPrefix) || "BRANCH".equals(bizPrefix) || planBiz.contains(bizPrefix)) {
        target.add(p);
      }
    }
  }

  private static AuthModels.LoginMode parseLoginMode(String raw) {
    if (raw == null || raw.isBlank()) return null;
    try {
      return AuthModels.LoginMode.valueOf(raw.trim().toUpperCase());
    } catch (IllegalArgumentException customMode) {
      return null;
    }
  }

  // ======================================================================
  // 一、统一主登录编排（策略核验 -> 检查点插槽 -> 签发正式 Token）
  // ======================================================================

  private static String nonBlank(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) return v;
    }
    return "";
  }

  private static String shortId(String prefix) {
    return prefix + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
  }

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override
      public String code() {
        return code;
      }

      @Override
      public String message() {
        return msg;
      }
    };
  }

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setPasswordEncoder(AuthModels.PasswordEncoderPort passwordEncoder) {
    this.passwordEncoder = passwordEncoder;
  }

  // ======================================================================
  // 二、扫码登录二维码生命周期
  // ======================================================================

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setLoginFailureLockService(LoginFailureLockService loginFailureLockService) {
    this.loginFailureLockService = loginFailureLockService;
  }

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setQrTicketService(QrTicketService qrTicketService) {
    this.qrTicketService = qrTicketService;
  }

  // ======================================================================
  // 三、计划切换与网点二次登录（同样复用 CredentialAuthenticator 策略链）
  // ======================================================================

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  public void setPreAuthStore(AuthModels.PreAuthSessionStorePort preAuthStore) {
    this.preAuthStore = preAuthStore;
  }

  public AuthDtos.LoginResponse login(AuthDtos.LoginRequest req) {
    String traceId = shortId("LGN");
    List<String> steps = new ArrayList<>();
    String subjectHint = nonBlank(req.username(), req.mobile(), req.qrTicket());
    String modeLabel = req.loginMode() != null ? req.loginMode() : "AUTO";

    AuthModels.SysUser candidateUser = resolveCandidateUser(req.channel(), req.username(), req.mobile());
    try {
      if (loginFailureLockService != null) {
        loginFailureLockService.ensureNotLocked(req.channel(), subjectHint, candidateUser);
      }
      AuthModels.LoginMode explicitMode = parseLoginMode(req.loginMode());
      CredentialAuthenticator.AuthCommand cmd = new CredentialAuthenticator.AuthCommand(
          req.channel(), explicitMode, req.loginMode(), req.username(), req.password(),
          req.smsCode(), req.ukeySignature(), req.mobile(), req.qrTicket(), true,
          req.credentials() != null ? req.credentials() : Map.of());

      CredentialAuthenticator strategy = resolveAuthenticator(cmd);
      steps.add("[1]匹配凭据策略:" + strategy.getClass().getSimpleName());

      CredentialAuthenticator.AuthenticatedPrincipal principal = strategy.authenticate(cmd);
      modeLabel = principal.modeCode() != null && !principal.modeCode().isBlank()
          ? principal.modeCode()
          : principal.mode().name();
      AuthModels.SysUser user = principal.user();
      if (loginFailureLockService != null) {
        loginFailureLockService.resetOnSuccess(req.channel(), subjectHint);
      }
      steps.add("[2]凭据核验通过:" + principal.traceDetail() + ",userId=" + user.userId());

      AuthModels.CustomerChannelConfig cfg = user.customerCode() != null
          ? repo.findCustomerConfig(user.customerCode()) : null;

      // 执行可插拔登录检查点插槽（例如 90 天人脸识别、协议签署）
      String preAuthToken = shortId("PRE");
      Set<String> completed = new LinkedHashSet<>();
      for (LoginCheckpoint cp : checkpoints) {
        LoginCheckpoint.CheckpointResult res = cp.evaluate(
            new LoginCheckpoint.LoginGateContext(req.channel(), modeLabel, user, cfg, false, preAuthToken, completed));
        if (!res.passed()) {
          steps.add("[3]检查点挂起(" + cp.checkpointCode() + "):" + res.traceNote());
          AuthModels.PreAuthSession preSession = new AuthModels.PreAuthSession(
              preAuthToken, req.channel(), modeLabel, user.userId(), user.username(),
              user.customerCode(), null, null, false, completed, Instant.now());
          saveJson(PRE_AUTH_PREFIX + preAuthToken, preSession, PRE_AUTH_TTL_SEC);

          recordLoginAudit(traceId, req.channel(), modeLabel, user.userId(), subjectHint,
              user.customerCode(), steps, "CHALLENGE_REQUIRED", res.challengeType());
          return AuthDtos.LoginResponse.challenge(req.channel(), preAuthToken, res.challengeType(), res.challengeData());
        }
        steps.add("[3]检查点通过(" + cp.checkpointCode() + "):" + res.traceNote());
        completed.add(cp.checkpointCode());
      }

      AuthDtos.LoginResponse resp = issueOfficialSession(
          req.channel(), user, modeLabel, null, null, false, traceId, steps);
      recordLoginAudit(traceId, req.channel(), modeLabel, user.userId(), subjectHint,
          user.customerCode(), steps, "SUCCESS", null);
      return resp;
    } catch (BusinessException ex) {
      if (loginFailureLockService != null && isCredentialFailureCode(ex.code())) {
        boolean locked = loginFailureLockService.recordFailure(req.channel(), subjectHint, candidateUser);
        if (locked) {
          steps.add("[!]失败次数超限触发数据库用户锁定");
        }
      }
      steps.add("[X]认证失败:" + ex.code() + "-" + ex.getMessage());
      recordLoginAudit(traceId, req.channel(), modeLabel,
          candidateUser != null ? candidateUser.userId() : null, subjectHint,
          candidateUser != null ? candidateUser.customerCode() : null, steps, "FAILED", ex.getMessage());
      throw ex;
    }
  }

  /**
   * 检查点完成后的恢复登录接口：继续评估剩余检查点，全部通过后签发正式 Sa-Token。
   */
  public AuthDtos.LoginResponse resumeLogin(AuthDtos.ResumeLoginRequest req) {
    AuthModels.PreAuthSession pre = loadPreAuthSession(req.preAuthToken());
    String traceId = shortId("RSM");
    List<String> steps = new ArrayList<>();
    steps.add("[1]恢复预认证会话:" + pre.preAuthToken() + ",completed=" + pre.completedCheckpoints());

    AuthModels.SysUser user = repo.findUserById(pre.userId());
    if (user == null || !user.enabled()) {
      throw new BusinessException(err("AUTH_USER_INVALID", "用户不存在或已停用"));
    }
    AuthModels.CustomerChannelConfig cfg = user.customerCode() != null
        ? repo.findCustomerConfig(user.customerCode()) : null;

    Set<String> completed = new LinkedHashSet<>(pre.completedCheckpoints());
    for (LoginCheckpoint cp : checkpoints) {
      LoginCheckpoint.CheckpointResult res = cp.evaluate(
          new LoginCheckpoint.LoginGateContext(pre.channel(), user, cfg, pre.secondaryAuth(), pre.preAuthToken(), completed));
      if (!res.passed()) {
        steps.add("[2]后续检查点挂起(" + cp.checkpointCode() + "):" + res.traceNote());
        recordLoginAudit(traceId, pre.channel(), pre.loginMode(), user.userId(), user.username(),
            user.customerCode(), steps, "CHALLENGE_REQUIRED", res.challengeType());
        return AuthDtos.LoginResponse.challenge(pre.channel(), pre.preAuthToken(), res.challengeType(), res.challengeData());
      }
      steps.add("[2]检查点通过(" + cp.checkpointCode() + ")");
      completed.add(cp.checkpointCode());
    }

    SaManager.getSaTokenDao().delete(PRE_AUTH_PREFIX + pre.preAuthToken());
    AuthDtos.LoginResponse resp = issueOfficialSession(
        pre.channel(), user, pre.loginMode(), pre.tellerId(), pre.targetPlanCode(), pre.secondaryAuth(), traceId, steps);
    recordLoginAudit(traceId, pre.channel(), pre.loginMode(), user.userId(), user.username(),
        user.customerCode(), steps, "SUCCESS", null);
    return resp;
  }

  // ======================================================================
  // 四、权限计算、代办授权与治理管理（全量变更流水审计）
  // ======================================================================

  /**
   * 外部人脸识别系统回调通知接口：校验通过后更新用户最近人脸验证时间并标记检查点完成。
   */
  public void handleFaceCallback(AuthDtos.FaceCallbackRequest req) {
    AuthModels.PreAuthSession pre = loadPreAuthSession(req.preAuthToken());
    if (!req.passed()) {
      log.warn("人脸识别回调未通过: preAuthToken={}, reason={}", req.preAuthToken(), req.reason());
      throw new BusinessException(err("AUTH_FACE_FAILED", "人脸识别未通过: " + req.reason()));
    }
    Instant now = Instant.now();
    repo.updateUserFaceVerifiedAt(pre.userId(), now);
    Set<String> completed = new LinkedHashSet<>(pre.completedCheckpoints());
    completed.add("FACE_VERIFY");
    AuthModels.PreAuthSession updated = new AuthModels.PreAuthSession(
        pre.preAuthToken(), pre.channel(), pre.loginMode(), pre.userId(), pre.username(),
        pre.customerCode(), pre.tellerId(), pre.targetPlanCode(), pre.secondaryAuth(), completed, pre.createdAt());
    saveJson(PRE_AUTH_PREFIX + pre.preAuthToken(), updated, PRE_AUTH_TTL_SEC);
    log.info("人脸识别回调成功并更新验证时间: userId={}, challengeId={}", pre.userId(), req.challengeId());
  }

  /**
   * 协议签署确认接口：将企业已签署协议版本持久化，并记录变更审计流水。
   */
  public void signAgreement(AuthDtos.AgreementSignRequest req) {
    AuthModels.PreAuthSession pre = loadPreAuthSession(req.preAuthToken());
    if (pre.customerCode() == null || pre.customerCode().isBlank()) {
      throw new BusinessException(err("AUTH_NO_CUSTOMER", "当前账号未绑定企业客户"));
    }
    AuthModels.CustomerChannelConfig before = repo.findCustomerConfig(pre.customerCode());
    Instant now = Instant.now();
    repo.updateCustomerAgreement(pre.customerCode(), req.agreementVersion(), pre.userId(), now);

    Set<String> completed = new LinkedHashSet<>(pre.completedCheckpoints());
    completed.add("SIGN_AGREEMENT");
    AuthModels.PreAuthSession updated = new AuthModels.PreAuthSession(
        pre.preAuthToken(), pre.channel(), pre.loginMode(), pre.userId(), pre.username(),
        pre.customerCode(), pre.tellerId(), pre.targetPlanCode(), pre.secondaryAuth(), completed, pre.createdAt());
    saveJson(PRE_AUTH_PREFIX + pre.preAuthToken(), updated, PRE_AUTH_TTL_SEC);

    recordChangeAudit("AGREEMENT", pre.customerCode(), "SIGN", pre.userId(),
        before != null ? before.acceptedAgreementVersion() : null, req.agreementVersion(), "首次登录签署服务协议");
  }

  public AuthDtos.QrTicketResponse createQrTicket() {
    if (qrTicketService != null) {
      return qrTicketService.createTicket();
    }
    String ticket = shortId("QR");
    AuthModels.QrTicketState state = new AuthModels.QrTicketState(ticket, "PENDING", null, Instant.now());
    saveJson(QrCodeAuthenticator.QR_CACHE_PREFIX + ticket, state, 300L);
    return new AuthDtos.QrTicketResponse(ticket, "https://auth.alpha.local/qr/confirm?ticket=" + ticket, "PENDING");
  }

  public AuthDtos.QrTicketResponse confirmQrTicket(AuthDtos.QrConfirmRequest req) {
    if (qrTicketService != null) {
      return qrTicketService.confirmTicket(req, ChannelType.INTERNET);
    }
    String key = QrCodeAuthenticator.QR_CACHE_PREFIX + req.qrTicket();
    AuthModels.QrTicketState existingQr = readJson(key, AuthModels.QrTicketState.class);
    if (existingQr == null) {
      throw new BusinessException(err("AUTH_QR_EXPIRED", "二维码已过期或不存在"));
    }
    AuthModels.SysUser user = repo.findUserByUsernameAndChannel(req.username(), ChannelType.INTERNET);
    if (user == null || !user.enabled()) {
      throw new BusinessException(err("AUTH_QR_USER_NOT_FOUND", "扫码确认的经办人账号无效"));
    }
    AuthModels.QrTicketState confirmed = new AuthModels.QrTicketState(req.qrTicket(), "CONFIRMED", user.userId(), Instant.now());
    saveJson(key, confirmed, 300L);
    log.info("扫码登录确认成功: qrTicket={}, userId={}", req.qrTicket(), user.userId());
    return new AuthDtos.QrTicketResponse(req.qrTicket(), null, "CONFIRMED");
  }

  public AuthDtos.LoginResponse switchPlan(ChannelType channel, String planCode) {
    StpLogic logic = channelManager.logic(channel);
    logic.checkLogin();
    AuthSessionContext cur = (AuthSessionContext) logic.getTokenSession().get(StpChannelManager.SESSION_KEY_CONTEXT);
    if (channel == ChannelType.BRANCH) {
      throw new BusinessException(err("AUTH_BRANCH_LOCKED", "网点渠道每次二次登录仅锁定单个计划，请退出二次登录后重新认证"));
    }

    List<AuthDtos.PlanOption> allowed = listAvailablePlans(channel, cur.loginUserId(), null);
    AuthDtos.PlanOption target = allowed.stream()
        .filter(p -> p.planCode().equals(planCode))
        .findFirst()
        .orElseThrow(() -> new BusinessException(err("AUTH_PLAN_FORBIDDEN", "无权访问该计划: " + planCode)));

    List<String> delegatedPlans = allowed.stream()
        .filter(AuthDtos.PlanOption::delegated)
        .map(AuthDtos.PlanOption::planCode)
        .toList();

    Set<String> eligibleBiz = computePlanEligibleBizTypes(target.planCode());
    AuthSessionContext updated = new AuthSessionContext(
        channel, cur.loginUserId(),
        channel == ChannelType.HQ ? cur.loginUserId() : cur.operatorId(),
        cur.tellerId(), planCode, delegatedPlans, cur.secondaryExpiresAt(),
        target.customerCode(), target.productCode(), target.operationMode(),
        target.accountManagerCode(), target.delegated(), target.delegatedFromPlan(), eligibleBiz);
    logic.getTokenSession().set(StpChannelManager.SESSION_KEY_CONTEXT, updated);

    log.info("切换当前办理计划: channel={}, userId={}, activePlan={}", channel, cur.loginUserId(), planCode);
    return buildLoginResponse(channel, logic, cur.loginUserId(), target, allowed);
  }

  public AuthDtos.LoginResponse exitPlan(ChannelType channel) {
    StpLogic logic = channelManager.logic(channel);
    logic.checkLogin();
    AuthSessionContext cur = (AuthSessionContext) logic.getTokenSession().get(StpChannelManager.SESSION_KEY_CONTEXT);
    AuthSessionContext updated = new AuthSessionContext(
        channel, cur.loginUserId(),
        channel == ChannelType.BRANCH ? null : cur.operatorId(),
        cur.tellerId(), null, List.of(), null);
    logic.getTokenSession().set(StpChannelManager.SESSION_KEY_CONTEXT, updated);
    return buildLoginResponse(channel, logic, cur.loginUserId(), null,
        listAvailablePlans(channel, cur.loginUserId(), null));
  }

  public AuthDtos.LoginResponse secondaryLoginBranch(AuthDtos.SecondaryLoginRequest req) {
    StpLogic branchLogic = channelManager.logic(ChannelType.BRANCH);
    branchLogic.checkLogin();
    AuthSessionContext cur = (AuthSessionContext) branchLogic.getTokenSession().get(StpChannelManager.SESSION_KEY_CONTEXT);

    String traceId = shortId("SEC");
    List<String> steps = new ArrayList<>();
    String subjectHint = nonBlank(req.operatorUsername(), req.mobile(), req.qrTicket());

    try {
      AuthModels.LoginMode explicitMode = parseLoginMode(req.loginMode());
      CredentialAuthenticator.AuthCommand cmd = new CredentialAuthenticator.AuthCommand(
          ChannelType.INTERNET, explicitMode, req.loginMode(), req.operatorUsername(), req.password(),
          req.smsCode(), req.ukeySignature(), req.mobile(), req.qrTicket(), false,
          req.credentials() != null ? req.credentials() : Map.of());

      CredentialAuthenticator strategy = resolveAuthenticator(cmd);
      steps.add("[1]二次认证匹配策略:" + strategy.getClass().getSimpleName());

      CredentialAuthenticator.AuthenticatedPrincipal principal = strategy.authenticate(cmd);
      AuthModels.SysUser operator = principal.user();
      steps.add("[2]经办人身份核验通过:userId=" + operator.userId());

      AuthModels.CustomerChannelConfig cfg = repo.findCustomerConfig(operator.customerCode());
      if (cfg == null || !cfg.branchEnabled()) {
        throw new BusinessException(err("AUTH_BRANCH_DISABLED", "该客户未开通网点柜面渠道"));
      }

      // 经办人亲临网点，强制踢出其可能在线的互联网会话，杜绝双端并发
      channelManager.logic(ChannelType.INTERNET).kickout(operator.userId());
      steps.add("[3]强踢经办人互联网在线会话:operatorId=" + operator.userId());

      List<AuthDtos.PlanOption> operatorPlans = listAvailablePlans(ChannelType.INTERNET, operator.userId(), null);
      AuthDtos.PlanOption target = operatorPlans.stream()
          .filter(p -> p.planCode().equals(req.targetPlanCode()))
          .findFirst()
          .orElseThrow(() -> new BusinessException(err("AUTH_PLAN_FORBIDDEN", "经办人无权操作指定计划")));

      Set<String> eligibleBiz = computePlanEligibleBizTypes(target.planCode());
      AuthSessionContext delegated = new AuthSessionContext(
          ChannelType.BRANCH, cur.loginUserId(), operator.userId(), cur.tellerId(),
          target.planCode(), List.of(), Instant.now().plusSeconds(900),
          target.customerCode(), target.productCode(), target.operationMode(),
          target.accountManagerCode(), target.delegated(), target.delegatedFromPlan(), eligibleBiz);
      branchLogic.getTokenSession().set(StpChannelManager.SESSION_KEY_CONTEXT, delegated);
      steps.add("[4]写入网点双审计会话:tellerId=" + cur.tellerId() + ",lockedPlan=" + target.planCode());

      recordLoginAudit(traceId, ChannelType.BRANCH, "SECONDARY_" + principal.mode().name(),
          operator.userId(), subjectHint, operator.customerCode(), steps, "SUCCESS", null);
      return buildLoginResponse(ChannelType.BRANCH, branchLogic, operator.userId(), target, List.of(target));
    } catch (BusinessException ex) {
      steps.add("[X]网点二次认证失败:" + ex.code() + "-" + ex.getMessage());
      recordLoginAudit(traceId, ChannelType.BRANCH, "SECONDARY_AUTH",
          null, subjectHint, null, steps, "FAILED", ex.getMessage());
      throw ex;
    }
  }

  public Set<String> computePlanEligibleBizTypes(String planCode) {
    AuthModels.PlanMetadata plan = repo.findPlan(planCode);
    if (plan == null) return Set.of();
    return planBizRuleEvaluator.evaluate(plan, repo.findAllPlanBizRules());
  }

  public AuthDtos.DelegationCheckResponse checkDelegation(
      String userId, String sourcePlanCode, String targetPlanCode, String bizType) {
    Set<String> targetEligible = computePlanEligibleBizTypes(targetPlanCode);
    if (!targetEligible.contains(bizType)) {
      return new AuthDtos.DelegationCheckResponse(false, "目标计划不允许办理该业务类型: " + bizType);
    }
    List<AuthModels.BizDelegation> list = repo.findActiveDelegationsForUser(userId, sourcePlanCode, Instant.now());
    boolean ok = list.stream().anyMatch(d ->
        d.sourcePlanCode().equals(targetPlanCode) && d.bizTypes().contains(bizType));
    return ok
        ? new AuthDtos.DelegationCheckResponse(true, "OK")
        : new AuthDtos.DelegationCheckResponse(false, "无该代办计划的有效授权");
  }

  public void openCustomerChannel(AuthDtos.OpenCustomerChannelRequest req) {
    AuthModels.CustomerChannelConfig before = repo.findCustomerConfig(req.customerCode());
    AuthModels.CustomerChannelConfig next = new AuthModels.CustomerChannelConfig(
        req.customerCode(), req.internetEnabled(), req.branchEnabled(), req.allowedLoginModes(),
        before != null ? before.acceptedAgreementVersion() : null,
        before != null ? before.agreementAcceptedBy() : null,
        before != null ? before.agreementAcceptedAt() : null);
    repo.saveCustomerConfig(next);
    recordChangeAudit("CUSTOMER_CHANNEL", req.customerCode(), before == null ? "CREATE" : "UPDATE",
        currentOperator(), before, next, "客户渠道服务开通/变更");
  }

  public AuthDtos.PlanOption createPlan(AuthDtos.CreatePlanRequest req) {
    AuthModels.PlanMetadata before = repo.findPlan(req.planCode());
    AuthModels.PlanMetadata plan = new AuthModels.PlanMetadata(
        req.planCode(), req.planName(), req.customerCode(),
        req.productCode(), req.operationMode(), req.accountManagerCode());
    repo.savePlan(plan);
    recordChangeAudit("PLAN", req.planCode(), before == null ? "CREATE" : "UPDATE",
        currentOperator(), before, plan, "新建/更新计划元数据");
    return new AuthDtos.PlanOption(
        plan.planCode(), plan.planName(), plan.customerCode(),
        plan.productCode(), plan.operationMode(), plan.accountManagerCode(), false, null);
  }

  public AuthDtos.CreateOperatorResponse createOperator(AuthDtos.CreateOperatorRequest req) {
    AuthModels.SysUser existing = repo.findUserByUsernameAndChannel(req.username(), ChannelType.INTERNET);
    String userId = existing != null ? existing.userId() : "u-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    String role = (req.roleCode() == null || req.roleCode().isBlank()) ? "ROLE_OP" : req.roleCode();
    List<String> plans = req.planCodes() == null ? List.of() : req.planCodes();
    AuthModels.SysUser user = new AuthModels.SysUser(
        userId, req.username(), passwordEncoder != null ? passwordEncoder.encode(req.password()) : req.password(), ChannelType.INTERNET,
        req.customerCode(), req.mobile(), true,
        existing != null ? existing.lastFaceVerifiedAt() : Instant.now());
    repo.saveUserAndPlanRoles(user, plans, role);
    recordChangeAudit("USER", userId, existing == null ? "CREATE" : "UPDATE",
        currentOperator(), existing, Map.of("username", req.username(), "plans", plans, "role", role), "新增/更新企业经办人");
    return new AuthDtos.CreateOperatorResponse(userId, req.username(), req.customerCode(), plans);
  }

  // ======================================================================
  // 五、内部编排与审计辅助方法
  // ======================================================================

  public void updateUserStatus(String userId, AuthDtos.UserStatusUpdateRequest req) {
    AuthModels.SysUser before = repo.findUserById(userId);
    if (before == null) {
      throw new BusinessException(err("AUTH_USER_NOT_FOUND", "用户不存在: " + userId));
    }
    repo.updateUserEnabled(userId, req.enabled());
    if (!req.enabled()) {
      channelManager.logic(before.channel()).kickout(userId);
    }
    recordChangeAudit("USER", userId, req.enabled() ? "ENABLE" : "DISABLE",
        currentOperator(), Map.of("enabled", before.enabled()), Map.of("enabled", req.enabled()), req.remark());
  }

  public void replaceUserPlanRoles(String userId, AuthDtos.GrantUserRoleRequest req) {
    Set<String> before = repo.findUserRolesOnPlan(userId, req.planCode());
    repo.replaceUserRolesOnPlan(userId, req.planCode(), req.roleCodes());
    recordChangeAudit("USER_PLAN_ROLE", userId + ":" + req.planCode(), "GRANT",
        currentOperator(), before, req.roleCodes(), req.remark());
  }

  public void replaceRolePermissions(String roleCode, AuthDtos.RolePermissionUpdateRequest req) {
    Set<String> before = repo.findRolePermissions(roleCode);
    repo.replaceRolePermissions(roleCode, req.permissionCodes());
    recordChangeAudit("ROLE_PERMISSION", roleCode, "UPDATE",
        currentOperator(), before, req.permissionCodes(), req.remark());
  }

  public String grantDelegation(AuthDtos.GrantDelegationRequest req) {
    Set<String> sourceEligible = computePlanEligibleBizTypes(req.sourcePlanCode());
    if (!sourceEligible.containsAll(req.bizTypes())) {
      throw new BusinessException(err("AUTH_DELEGATE_EXCEED", "代办授权范围超出本计划可办业务范围"));
    }
    String id = UUID.randomUUID().toString().replace("-", "");
    AuthModels.BizDelegation d = new AuthModels.BizDelegation(
        id, req.sourcePlanCode(), req.targetType(), req.targetId(),
        req.bizTypes(), req.validFrom(), req.validTo());
    repo.saveDelegation(d);
    recordChangeAudit("DELEGATION", id, "GRANT", currentOperator(), null, d, "新增计划代办授权");
    return id;
  }

  public List<AuthDtos.LoginLogView> listLoginLogs(int limit) {
    return repo.findRecentLoginLogs(Math.min(Math.max(limit, 1), 200)).stream()
        .map(r -> new AuthDtos.LoginLogView(
            r.loginTraceId(), r.channel().name(), r.loginMode(), r.userId(),
            r.usernameOrMobile(), r.customerCode(), r.stepTrace(),
            r.resultStatus(), r.failureReason(), r.occurredAt()))
        .toList();
  }

  public List<AuthDtos.ChangeAuditLogView> listChangeAudits(String targetType, int limit) {
    return repo.findRecentChangeAudits(targetType, Math.min(Math.max(limit, 1), 200)).stream()
        .map(r -> new AuthDtos.ChangeAuditLogView(
            r.auditId(), r.targetType(), r.targetId(), r.action(),
            r.operatorId(), r.beforeJson(), r.afterJson(), r.remark(), r.occurredAt()))
        .toList();
  }

  private CredentialAuthenticator resolveAuthenticator(CredentialAuthenticator.AuthCommand cmd) {
    String modeCode = cmd.effectiveModeCode();
    if (modeCode != null && !modeCode.isBlank()) {
      CredentialAuthenticator exact = authenticatorsByMode.get(modeCode);
      if (exact != null) {
        return exact;
      }
    }
    return authenticators.stream()
        .filter(a -> a.supports(cmd))
        .findFirst()
        .orElseThrow(() -> new BusinessException(err("AUTH_UNSUPPORTED_MODE", "不支持的登录凭据方式")));
  }

  private AuthModels.SysUser resolveCandidateUser(
      ChannelType channel, String username, String mobile) {
    if (channel == null) {
      return null;
    }
    if (username != null && !username.isBlank()) {
      return repo.findUserByUsernameAndChannel(username, channel);
    }
    if (mobile != null && !mobile.isBlank()) {
      return repo.findUserByMobileAndChannel(mobile, channel);
    }
    return null;
  }

  private AuthDtos.LoginResponse issueOfficialSession(
      ChannelType channel, AuthModels.SysUser user, String modeLabel,
      String tellerId, String lockedPlan, boolean secondaryAuth,
      String traceId, List<String> steps) {
    StpLogic logic = channelManager.logic(channel);
    if (!secondaryAuth) {
      logic.login(user.userId());
      String opId = channel == ChannelType.INTERNET ? user.userId() : null;
      String tId = channel == ChannelType.BRANCH ? user.userId() : null;
      AuthSessionContext ctx = new AuthSessionContext(
          channel, user.userId(), opId, tId, null, List.of(), null);
      logic.getTokenSession().set(StpChannelManager.SESSION_KEY_CONTEXT, ctx);
    }

    List<AuthDtos.PlanOption> plans = listAvailablePlans(channel, user.userId(), null);
    String autoPlan = lockedPlan != null
        ? lockedPlan
        : (channel == ChannelType.INTERNET && plans.size() == 1 ? plans.get(0).planCode() : null);

    if (autoPlan != null && !secondaryAuth) {
      steps.add("[4]单计划自动锁定并刷新权限:" + autoPlan);
      return switchPlan(channel, autoPlan);
    }

    AuthDtos.PlanOption activeOpt = autoPlan == null ? null
        : plans.stream().filter(p -> p.planCode().equals(autoPlan)).findFirst().orElse(null);
    steps.add("[4]签发正式Sa-Token成功:tokenName=" + logic.getTokenName());
    return buildLoginResponse(channel, logic, user.userId(), activeOpt, plans);
  }

  private AuthModels.PreAuthSession loadPreAuthSession(String preAuthToken) {
    if (preAuthToken == null || preAuthToken.isBlank()) {
      throw new BusinessException(err("AUTH_PREAUTH_MISSING", "缺少预认证票据 preAuthToken"));
    }
    AuthModels.PreAuthSession pre = readJson(PRE_AUTH_PREFIX + preAuthToken, AuthModels.PreAuthSession.class);
    if (pre == null) {
      throw new BusinessException(err("AUTH_PREAUTH_EXPIRED", "预认证会话不存在或已过期，请重新登录"));
    }
    return pre;
  }

  private List<AuthDtos.PlanOption> listAvailablePlans(ChannelType channel, String userId, String currentPlan) {
    List<AuthDtos.PlanOption> result = new ArrayList<>();
    List<AuthModels.PlanMetadata> base = (channel == ChannelType.HQ)
        ? repo.findAllPlans()
        : repo.findDirectPlansForUser(userId);
    Set<String> seen = new HashSet<>();
    for (AuthModels.PlanMetadata p : base) {
      seen.add(p.planCode());
      result.add(new AuthDtos.PlanOption(
          p.planCode(), p.planName(), p.customerCode(), p.productCode(),
          p.operationMode(), p.accountManagerCode(), false, null));
    }
    if (channel == ChannelType.INTERNET) {
      for (AuthModels.BizDelegation d : repo.findActiveDelegationsForUser(userId, currentPlan, Instant.now())) {
        if (!seen.contains(d.sourcePlanCode())) {
          AuthModels.PlanMetadata p = repo.findPlan(d.sourcePlanCode());
          if (p != null) {
            seen.add(p.planCode());
            result.add(new AuthDtos.PlanOption(
                p.planCode(), p.planName(), p.customerCode(), p.productCode(),
                p.operationMode(), p.accountManagerCode(), true, d.sourcePlanCode()));
          }
        }
      }
    }
    return result;
  }

  private AuthDtos.LoginResponse buildLoginResponse(
      ChannelType channel, StpLogic logic, String effectiveUserId,
      AuthDtos.PlanOption activePlan, List<AuthDtos.PlanOption> plans) {
    Set<String> perms = new LinkedHashSet<>();
    Set<String> planBiz = activePlan != null ? computePlanEligibleBizTypes(activePlan.planCode()) : Set.of();
    if (activePlan != null) {
      filterAndAddPermissions(perms, repo.findUserPermissionsOnPlan(effectiveUserId, activePlan.planCode()), planBiz);
    }
    if (channel != ChannelType.INTERNET) {
      Set<String> globalPerms = repo.findUserPermissionsOnPlan(effectiveUserId, "GLOBAL");
      if (activePlan != null) {
        filterAndAddPermissions(perms, globalPerms, planBiz);
      } else {
        perms.addAll(globalPerms);
      }
    }
    // 将当前会话生效权限码同步写入 Sa-Token TokenSession，供各微服务 AlphaStpInterface / @CheckPermission 实时校验
    if (logic.getTokenSession() != null) {
      logic.getTokenSession().set(StpChannelManager.SESSION_KEY_PERMISSIONS, new LinkedHashSet<>(perms));
    }

    String opMode = activePlan != null ? activePlan.operationMode() : null;
    List<AuthDtos.MenuNode> menus = repo.findMenusByChannel(channel).stream()
        .filter(m -> !m.planRequired() || activePlan != null)
        .filter(m -> m.operationMode() == null || "ALL".equals(m.operationMode()) || m.operationMode().equals(opMode))
        .filter(m -> m.permissionCode() == null || perms.stream().anyMatch(p -> p.equals(m.permissionCode()) || p.endsWith(":*")))
        .map(m -> new AuthDtos.MenuNode(m.menuCode(), m.menuName(), m.path(), m.operationMode(), m.permissionCode()))
        .toList();

    return AuthDtos.LoginResponse.success(
        channel, logic.getTokenName(), logic.getTokenValue(),
        effectiveUserId, activePlan != null ? activePlan.planCode() : null,
        plans, menus, perms);
  }

  private void recordLoginAudit(
      String traceId, ChannelType channel, String mode, String userId,
      String subject, String customerCode, List<String> steps, String status, String errReason) {
    String traceStr = String.join(" -> ", steps);
    Instant now = Instant.now();
    if ("FAILED".equals(status)) {
      log.warn("登录审计[FAILED] traceId={}, channel={}, mode={}, subject={}, steps={}",
          traceId, channel, mode, subject, traceStr);
    } else {
      log.info("登录审计[{}] traceId={}, channel={}, mode={}, userId={}, steps={}",
          status, traceId, channel, mode, userId, traceStr);
    }
    repo.saveLoginLog(new AuthModels.LoginLogRecord(
        traceId, channel, mode, userId, subject, customerCode, traceStr, status, errReason, now));
    eventPublisher.publish(new AuthModels.LoginOutcomeEvent(
        traceId, channel, mode, userId, customerCode, status, traceStr, now));
  }

  private void recordChangeAudit(
      String targetType, String targetId, String action, String operatorId,
      Object beforeObj, Object afterObj, String remark) {
    String auditId = shortId("AUD");
    Instant now = Instant.now();
    String bj = toJsonQuiet(beforeObj);
    String aj = toJsonQuiet(afterObj);
    repo.saveChangeAudit(new AuthModels.ChangeAuditRecord(
        auditId, targetType, targetId, action, operatorId, bj, aj, remark, now));
    eventPublisher.publish(new AuthModels.AuthMetadataChangedEvent(
        auditId, targetType, targetId, action, operatorId, remark, now));
    log.info("权限变更审计 auditId={}, target={}:{}, action={}, operator={}",
        auditId, targetType, targetId, action, operatorId);
  }

  private String currentOperator() {
    return authContext.current().map(AuthSessionContext::auditOperatorId).orElse("SYSTEM");
  }

  private void saveJson(String key, Object val, long ttlSec) {
    try {
      SaManager.getSaTokenDao().set(key, objectMapper.writeValueAsString(val), ttlSec);
    } catch (Exception e) {
      throw new IllegalStateException("序列化缓存对象失败: " + key, e);
    }
  }

  private <T> T readJson(String key, Class<T> type) {
    String json = SaManager.getSaTokenDao().get(key);
    if (json == null || json.isBlank()) return null;
    try {
      return objectMapper.readValue(json, type);
    } catch (Exception e) {
      throw new IllegalStateException("反序列化缓存对象失败: " + key, e);
    }
  }

  private String toJsonQuiet(Object o) {
    if (o == null) return null;
    try {
      return objectMapper.writeValueAsString(o);
    } catch (Exception e) {
      return String.valueOf(o);
    }
  }
}
