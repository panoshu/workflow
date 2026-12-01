package com.alpha.auth.application.strategy;

import com.alpha.auth.domain.model.AuthModels;
import com.alpha.auth.domain.model.CredentialAuthenticator;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import org.springframework.stereotype.Component;

/**
 * 账号 + 密码 + 短信验证码/动态口令认证策略（支持三渠道主登录与网点二次登录）。
 */
@Component
public class PasswordSmsAuthenticator implements CredentialAuthenticator {

  private final AuthModels.AuthRepository repo;
  private final AuthModels.SmsVerifierPort smsVerifier;

  public PasswordSmsAuthenticator(AuthModels.AuthRepository repo, AuthModels.SmsVerifierPort smsVerifier) {
    this.repo = repo;
    this.smsVerifier = smsVerifier;
  }

  @Override
  public boolean supports(AuthCommand cmd) {
    if (cmd.explicitMode() != null) {
      return cmd.explicitMode() == AuthModels.LoginMode.SMS_PWD;
    }
    // 兼容旧版未传 loginMode 且未传 ukeySignature/qrTicket 的默认请求
    return (cmd.ukeySignature() == null || cmd.ukeySignature().isBlank())
        && (cmd.qrTicket() == null || cmd.qrTicket().isBlank())
        && (cmd.username() != null && !cmd.username().isBlank());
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
      if (!cfg.allowedLoginModes().contains("SMS_PWD")) {
        throw new BusinessException(err("AUTH_MODE_DISABLED", "该客户未开通短信+密码登录方式"));
      }
    }
    if (!smsVerifier.verify(cmd.username(), cmd.smsCode())) {
      throw new BusinessException(err("AUTH_SMS_FAILED", "短信验证码或动态口令错误"));
    }
    return new AuthenticatedPrincipal(user, AuthModels.LoginMode.SMS_PWD, "账号密码+短信核验通过");
  }

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override public String code() { return code; }
      @Override public String message() { return msg; }
    };
  }
}
