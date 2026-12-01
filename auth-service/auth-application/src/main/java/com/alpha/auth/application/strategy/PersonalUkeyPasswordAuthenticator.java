package com.alpha.auth.application.strategy;

import com.alpha.auth.domain.model.AuthModels;
import com.alpha.auth.domain.model.CredentialAuthenticator;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import org.springframework.stereotype.Component;

/**
 * 个人账号 + 密码 + UKEY 签名认证策略。
 */
@Component
public class PersonalUkeyPasswordAuthenticator implements CredentialAuthenticator {

  private final AuthModels.AuthRepository repo;
  private final AuthModels.UkeyVerifierPort ukeyVerifier;

  public PersonalUkeyPasswordAuthenticator(
      AuthModels.AuthRepository repo, AuthModels.UkeyVerifierPort ukeyVerifier) {
    this.repo = repo;
    this.ukeyVerifier = ukeyVerifier;
  }

  @Override
  public boolean supports(AuthCommand cmd) {
    if (cmd.explicitMode() != null) {
      return cmd.explicitMode() == AuthModels.LoginMode.UKEY_PWD;
    }
    return cmd.ukeySignature() != null && !cmd.ukeySignature().isBlank()
        && cmd.username() != null && !cmd.username().isBlank();
  }

  @Override
  public AuthenticatedPrincipal authenticate(AuthCommand cmd) {
    AuthModels.SysUser user = repo.findUserByUsernameAndChannel(cmd.username(), cmd.channel());
    if (user == null || !user.enabled() || !user.passwordHash().equals(cmd.password())) {
      throw new BusinessException(err("AUTH_BAD_CRED", "用户名或密码错误"));
    }
    if (cmd.requireCustomerChannelCheck() && cmd.channel() == ChannelType.INTERNET) {
      AuthModels.CustomerChannelConfig cfg = repo.findCustomerConfig(user.customerCode());
      if (cfg == null || !cfg.internetEnabled()) {
        throw new BusinessException(err("AUTH_CHANNEL_DISABLED", "该客户未开通网上渠道"));
      }
      if (!cfg.allowedLoginModes().contains("UKEY_PWD")) {
        throw new BusinessException(err("AUTH_MODE_DISABLED", "该客户未开通 UKEY+密码登录方式"));
      }
    }
    if (!ukeyVerifier.verify(cmd.username(), cmd.ukeySignature())) {
      throw new BusinessException(err("AUTH_UKEY_FAILED", "个人 UKEY 验签失败"));
    }
    return new AuthenticatedPrincipal(user, AuthModels.LoginMode.UKEY_PWD, "个人UKEY验签通过");
  }

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override public String code() { return code; }
      @Override public String message() { return msg; }
    };
  }
}
