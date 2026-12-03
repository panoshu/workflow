package com.alpha.auth.application.strategy;

import com.alpha.auth.application.service.CustomerChannelPolicyValidator;
import com.alpha.auth.domain.model.AuthModels;
import com.alpha.auth.domain.model.CredentialAuthenticator;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 企业级 UKEY + 经办人手机号免密登录策略（适用于互联网渠道主登录与网点柜面二次认证）。
 */
@Component
public class EnterpriseUkeyMobileAuthenticator implements CredentialAuthenticator {

  public static final String MODE_CODE = AuthModels.LoginMode.ENTERPRISE_UKEY_MOBILE.name();

  private final AuthModels.AuthRepository repo;
  private final AuthModels.UkeyVerifierPort ukeyVerifier;
  private final CustomerChannelPolicyValidator channelPolicyValidator;

  @Autowired
  public EnterpriseUkeyMobileAuthenticator(
      AuthModels.AuthRepository repo,
      AuthModels.UkeyVerifierPort ukeyVerifier,
      CustomerChannelPolicyValidator channelPolicyValidator) {
    this.repo = repo;
    this.ukeyVerifier = ukeyVerifier;
    this.channelPolicyValidator = channelPolicyValidator;
  }

  public EnterpriseUkeyMobileAuthenticator(
      AuthModels.AuthRepository repo, AuthModels.UkeyVerifierPort ukeyVerifier) {
    this(repo, ukeyVerifier, new CustomerChannelPolicyValidator(repo));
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

  @Override
  public String modeCode() {
    return MODE_CODE;
  }

  @Override
  public boolean supports(AuthCommand cmd) {
    if (cmd.effectiveModeCode() != null) {
      return MODE_CODE.equals(cmd.effectiveModeCode());
    }
    String user = cmd.credential("username", cmd.username());
    String mobile = cmd.credential("mobile", cmd.mobile());
    String ukey = cmd.credential("ukeySignature", cmd.ukeySignature());
    return (user == null || user.isBlank())
        && mobile != null && !mobile.isBlank()
        && ukey != null && !ukey.isBlank();
  }

  @Override
  public AuthenticatedPrincipal authenticate(AuthCommand cmd) {
    if (cmd.channel() != ChannelType.INTERNET) {
      throw new BusinessException(err("AUTH_MODE_UNSUPPORTED", "企业UKEY+手机号仅支持企业经办人身份校验"));
    }
    String ukeySig = cmd.credential("ukeySignature", cmd.ukeySignature());
    String mobile = cmd.credential("mobile", cmd.mobile());

    AuthModels.UkeyVerificationResult ukeyRes = ukeyVerifier.verifyEnterpriseUkey(ukeySig);
    if (ukeyRes == null || !ukeyRes.valid() || ukeyRes.customerCode() == null) {
      throw new BusinessException(err("AUTH_ENT_UKEY_FAILED", "企业 UKEY 验签失败或未绑定客户"));
    }
    String ukeyCustomer = ukeyRes.customerCode();

    channelPolicyValidator.validateChannelAndMode(
        cmd.channel(), ukeyCustomer, MODE_CODE, cmd.requireCustomerChannelCheck());

    AuthModels.SysUser user = repo.findUserByMobileAndChannel(mobile, ChannelType.INTERNET);
    if (user == null) {
      throw new BusinessException(err("AUTH_MOBILE_NOT_FOUND", "手机号未关联经办人账号"));
    }
    if (!user.enabled()) {
      throw new BusinessException(err("AUTH_USER_LOCKED", "账号已被锁定或停用，请联系管理员解锁"));
    }

    List<AuthModels.PlanMetadata> plans = repo.findDirectPlansForUser(user.userId());
    boolean hasPlanInCustomer = plans.stream().anyMatch(p -> ukeyCustomer.equals(p.customerCode()));
    if (!hasPlanInCustomer) {
      throw new BusinessException(err("AUTH_UKEY_MOBILE_MISMATCH",
          "该手机号经办人无权操作 UKEY 所属企业(" + ukeyCustomer + ")下的任何计划"));
    }

    return new AuthenticatedPrincipal(
        user,
        AuthModels.LoginMode.ENTERPRISE_UKEY_MOBILE,
        MODE_CODE,
        "企业UKEY验签通过(customer=" + ukeyCustomer + ",sn=" + ukeyRes.serialNo() + ")且手机号匹配经办人计划权限");
  }
}
