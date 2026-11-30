package com.alpha.auth.application.service;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpLogic;
import com.alpha.auth.api.dto.AuthDtos;
import com.alpha.auth.domain.model.AuthModels;
import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.AuthSessionContext;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.auth.starter.StpChannelManager;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class AuthApplicationService {

  private static final Logger log = LoggerFactory.getLogger(AuthApplicationService.class);

  private final StpChannelManager channelManager;
  private final AuthContextAccessor authContext;
  private final AuthModels.AuthRepository repo;
  private final AuthModels.SmsVerifierPort smsVerifier;
  private final AuthModels.UkeyVerifierPort ukeyVerifier;

  public AuthApplicationService(
      StpChannelManager channelManager,
      AuthContextAccessor authContext,
      AuthModels.AuthRepository repo,
      AuthModels.SmsVerifierPort smsVerifier,
      AuthModels.UkeyVerifierPort ukeyVerifier) {
    this.channelManager = channelManager;
    this.authContext = authContext;
    this.repo = repo;
    this.smsVerifier = smsVerifier;
    this.ukeyVerifier = ukeyVerifier;
  }

  public AuthDtos.LoginResponse login(AuthDtos.LoginRequest req) {
    AuthModels.SysUser user = repo.findUserByUsernameAndChannel(req.username(), req.channel());
    if (user == null || !user.enabled() || !user.passwordHash().equals(req.password())) {
      throw new BusinessException(err("AUTH_BAD_CRED", "用户名或密码错误"));
    }

    if (req.channel() == ChannelType.INTERNET) {
      AuthModels.CustomerChannelConfig cfg = repo.findCustomerConfig(user.customerCode());
      if (cfg == null || !cfg.internetEnabled()) {
        throw new BusinessException(err("AUTH_CHANNEL_DISABLED", "该客户未开通网上渠道"));
      }
      boolean usedUkey = req.ukeySignature() != null && !req.ukeySignature().isBlank();
      if (usedUkey) {
        if (!cfg.allowedLoginModes().contains("UKEY_PWD") || !ukeyVerifier.verify(req.username(), req.ukeySignature())) {
          throw new BusinessException(err("AUTH_UKEY_FAILED", "UKEY 验签失败或未开通"));
        }
      } else {
        if (!cfg.allowedLoginModes().contains("SMS_PWD") || !smsVerifier.verify(req.username(), req.smsCode())) {
          throw new BusinessException(err("AUTH_SMS_FAILED", "短信验证码错误"));
        }
      }
    } else {
      if (!smsVerifier.verify(req.username(), req.smsCode())) {
        throw new BusinessException(err("AUTH_SMS_FAILED", "短信验证码错误"));
      }
    }

    StpLogic logic = channelManager.logic(req.channel());
    logic.login(user.userId());

    String tellerId = req.channel() == ChannelType.BRANCH ? user.userId() : null;
    String operatorId = req.channel() == ChannelType.INTERNET ? user.userId() : null;

    AuthSessionContext ctx = new AuthSessionContext(
        req.channel(), user.userId(), operatorId, tellerId, null, List.of(), null);
    logic.getTokenSession().set(StpChannelManager.SESSION_KEY_CONTEXT, ctx);

    List<AuthDtos.PlanOption> plans = listAvailablePlans(req.channel(), user.userId(), null);
    String activePlan = (req.channel() == ChannelType.INTERNET && plans.size() == 1)
        ? plans.get(0).planCode() : null;
    if (activePlan != null) {
      return switchPlan(req.channel(), activePlan);
    }

    log.info("用户登录成功: channel={}, userId={}", req.channel(), user.userId());
    return buildLoginResponse(req.channel(), logic, user.userId(), null, plans);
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

    AuthSessionContext updated = new AuthSessionContext(
        channel, cur.loginUserId(),
        channel == ChannelType.HQ ? cur.loginUserId() : cur.operatorId(),
        cur.tellerId(), planCode, delegatedPlans, cur.secondaryExpiresAt());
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

    AuthModels.SysUser operator = repo.findUserByUsernameAndChannel(req.operatorUsername(), ChannelType.INTERNET);
    if (operator == null || !operator.passwordHash().equals(req.password())) {
      throw new BusinessException(err("AUTH_SEC_BAD_CRED", "经办人二次认证失败"));
    }
    AuthModels.CustomerChannelConfig cfg = repo.findCustomerConfig(operator.customerCode());
    if (cfg == null || !cfg.branchEnabled()) {
      throw new BusinessException(err("AUTH_BRANCH_DISABLED", "该客户未开通网点柜面渠道"));
    }
    if (!smsVerifier.verify(req.operatorUsername(), req.smsCode())) {
      throw new BusinessException(err("AUTH_SMS_FAILED", "经办人短信验证码错误"));
    }

    // 经办人亲临网点，自动踢掉其可能在线的互联网会话，杜绝双端并存
    channelManager.logic(ChannelType.INTERNET).kickout(operator.userId());

    List<AuthDtos.PlanOption> operatorPlans = listAvailablePlans(ChannelType.INTERNET, operator.userId(), null);
    AuthDtos.PlanOption target = operatorPlans.stream()
        .filter(p -> p.planCode().equals(req.targetPlanCode()))
        .findFirst()
        .orElseThrow(() -> new BusinessException(err("AUTH_PLAN_FORBIDDEN", "经办人无权操作指定计划")));

    AuthSessionContext delegated = new AuthSessionContext(
        ChannelType.BRANCH, cur.loginUserId(), operator.userId(), cur.tellerId(),
        target.planCode(), List.of(), Instant.now().plusSeconds(900));
    branchLogic.getTokenSession().set(StpChannelManager.SESSION_KEY_CONTEXT, delegated);

    log.info("网点二次登录成功: tellerId={}, operatorId={}, lockedPlan={}",
        cur.tellerId(), operator.userId(), target.planCode());
    return buildLoginResponse(ChannelType.BRANCH, branchLogic, operator.userId(), target, List.of(target));
  }

  public Set<String> computePlanEligibleBizTypes(String planCode) {
    AuthModels.PlanMetadata plan = repo.findPlan(planCode);
    if (plan == null) return Set.of();

    Set<String> allowed = new HashSet<>(Set.of("ANNUITY_ENROLL", "ANNUITY_PAY", "ANNUITY_TRANSFER"));
    for (AuthModels.PlanBizRule rule : repo.findAllPlanBizRules()) {
      boolean matched = switch (rule.matchDimension()) {
        case "OPERATION_MODE" -> plan.operationMode().equals(rule.matchValue());
        case "ACCOUNT_MANAGER" -> plan.accountManagerCode().equals(rule.matchValue());
        case "PRODUCT" -> plan.productCode().equals(rule.matchValue());
        case "CUSTOMER" -> plan.customerCode().equals(rule.matchValue());
        case "PLAN_OVERRIDE" -> plan.planCode().equals(rule.matchValue());
        default -> false;
      };
      if (matched) {
        if (rule.allowBizTypes() != null) allowed.addAll(rule.allowBizTypes());
        if (rule.denyBizTypes() != null) allowed.removeAll(rule.denyBizTypes());
      }
    }
    return Set.copyOf(allowed);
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
    repo.saveCustomerConfig(new AuthModels.CustomerChannelConfig(
        req.customerCode(), req.internetEnabled(), req.branchEnabled(), req.allowedLoginModes()));
  }

  public String grantDelegation(AuthDtos.GrantDelegationRequest req) {
    Set<String> sourceEligible = computePlanEligibleBizTypes(req.sourcePlanCode());
    if (!sourceEligible.containsAll(req.bizTypes())) {
      throw new BusinessException(err("AUTH_DELEGATE_EXCEED", "代办授权范围超出本计划可办业务范围"));
    }
    String id = UUID.randomUUID().toString().replace("-", "");
    repo.saveDelegation(new AuthModels.BizDelegation(
        id, req.sourcePlanCode(), req.targetType(), req.targetId(),
        req.bizTypes(), req.validFrom(), req.validTo()));
    return id;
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
    if (activePlan != null) {
      Set<String> planBiz = computePlanEligibleBizTypes(activePlan.planCode());
      if (channel == ChannelType.HQ) {
        planBiz.forEach(b -> perms.add(b + ":*"));
      } else {
        for (String p : repo.findUserPermissionsOnPlan(effectiveUserId, activePlan.planCode())) {
          String bizPrefix = p.contains(":") ? p.substring(0, p.indexOf(':')) : p;
          if ("SYS".equals(bizPrefix) || planBiz.contains(bizPrefix)) {
            perms.add(p);
          }
        }
      }
    }
    if (channel != ChannelType.INTERNET) {
      perms.addAll(repo.findUserPermissionsOnPlan(effectiveUserId, "GLOBAL"));
    }

    String opMode = activePlan != null ? activePlan.operationMode() : null;
    List<AuthDtos.MenuNode> menus = repo.findMenusByChannel(channel).stream()
        .filter(m -> !m.planRequired() || activePlan != null)
        .filter(m -> m.operationMode() == null || "ALL".equals(m.operationMode()) || m.operationMode().equals(opMode))
        .filter(m -> m.permissionCode() == null || perms.stream().anyMatch(p -> p.equals(m.permissionCode()) || p.endsWith(":*")))
        .map(m -> new AuthDtos.MenuNode(m.menuCode(), m.menuName(), m.path(), m.operationMode(), m.permissionCode()))
        .toList();

    return new AuthDtos.LoginResponse(
        channel, logic.getTokenName(), logic.getTokenValue(),
        effectiveUserId, activePlan != null ? activePlan.planCode() : null,
        plans, menus, perms);
  }

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override public String code() { return code; }
      @Override public String message() { return msg; }
    };
  }
}
