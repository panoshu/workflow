package com.alpha.auth.application.strategy;

import com.alpha.auth.domain.model.AuthModels;
import com.alpha.auth.domain.model.CredentialAuthenticator;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 企业级 UKEY + 经办人手机号免密登录策略（适用于互联网渠道主登录与网点柜面二次认证）：
 * 1. 校验企业 UKEY 证书并解析出绑定的企业客户号 customerCode；
 * 2. 根据经办人手机号查询 INTERNET 经办人账号；
 * 3. 校验该经办人在该企业客户号名下的计划中拥有至少 1 个有效计划权限。
 */
@Component
public class EnterpriseUkeyMobileAuthenticator implements CredentialAuthenticator {

  private final AuthModels.AuthRepository repo;
  private final AuthModels.UkeyVerifierPort ukeyVerifier;

  public EnterpriseUkeyMobileAuthenticator(
      AuthModels.AuthRepository repo, AuthModels.UkeyVerifierPort ukeyVerifier) {
    this.repo = repo;
    this.ukeyVerifier = ukeyVerifier;
  }

  @Override
  public boolean supports(AuthCommand cmd) {
    if (cmd.explicitMode() != null) {
      return cmd.explicitMode() == AuthModels.LoginMode.ENTERPRISE_UKEY_MOBILE;
    }
    return (cmd.username() == null || cmd.username().isBlank())
        && cmd.mobile() != null && !cmd.mobile().isBlank()
        && cmd.ukeySignature() != null && !cmd.ukeySignature().isBlank();
  }

  @Override
  public AuthenticatedPrincipal authenticate(AuthCommand cmd) {
    if (cmd.channel() != ChannelType.INTERNET) {
      throw new BusinessException(err("AUTH_MODE_UNSUPPORTED", "企业UKEY+手机号仅支持企业经办人身份校验"));
    }
    AuthModels.UkeyVerificationResult ukeyRes = ukeyVerifier.verifyEnterpriseUkey(cmd.ukeySignature());
    if (ukeyRes == null || !ukeyRes.valid() || ukeyRes.customerCode() == null) {
      throw new BusinessException(err("AUTH_ENT_UKEY_FAILED", "企业 UKEY 验签失败或未绑定客户"));
    }
    String ukeyCustomer = ukeyRes.customerCode();

    AuthModels.CustomerChannelConfig cfg = repo.findCustomerConfig(ukeyCustomer);
    if (cfg == null || (cmd.requireCustomerChannelCheck() && !cfg.internetEnabled())) {
      throw new BusinessException(err("AUTH_CHANNEL_DISABLED", "UKEY 对应客户未开通该渠道服务: " + ukeyCustomer));
    }

    AuthModels.SysUser user = repo.findUserByMobileAndChannel(cmd.mobile(), ChannelType.INTERNET);
    if (user == null || !user.enabled()) {
      throw new BusinessException(err("AUTH_MOBILE_NOT_FOUND", "手机号未关联有效经办人账号"));
    }

    // 校验该经办人在 UKEY 所属企业下的计划是否拥有操作权限
    List<AuthModels.PlanMetadata> plans = repo.findDirectPlansForUser(user.userId());
    boolean hasPlanInCustomer = plans.stream().anyMatch(p -> ukeyCustomer.equals(p.customerCode()));
    if (!hasPlanInCustomer) {
      throw new BusinessException(err("AUTH_UKEY_MOBILE_MISMATCH",
          "该手机号经办人无权操作 UKEY 所属企业(" + ukeyCustomer + ")下的任何计划"));
    }

    return new AuthenticatedPrincipal(
        user,
        AuthModels.LoginMode.ENTERPRISE_UKEY_MOBILE,
        "企业UKEY验签通过(customer=" + ukeyCustomer + ",sn=" + ukeyRes.serialNo() + ")且手机号匹配经办人计划权限");
  }

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override public String code() { return code; }
      @Override public String message() { return msg; }
    };
  }
}
