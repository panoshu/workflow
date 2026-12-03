package com.alpha.auth.application.strategy;

import com.alpha.auth.application.service.CustomerChannelPolicyValidator;
import com.alpha.auth.application.service.PasswordCredentialVerifier;
import com.alpha.auth.domain.model.AuthModels;
import com.alpha.auth.domain.model.CredentialAuthenticator;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 账号 + 密码 + 短信验证码/动态口令认证策略（支持三渠道主登录与网点二次登录）。
 */
@Component
public class PasswordSmsAuthenticator implements CredentialAuthenticator {

  public static final String MODE_CODE = AuthModels.LoginMode.SMS_PWD.name();

  private final AuthModels.AuthRepository repo;
  private final AuthModels.SmsVerifierPort smsVerifier;
  private final CustomerChannelPolicyValidator channelPolicyValidator;
  private final PasswordCredentialVerifier passwordVerifier;

  @Autowired
  public PasswordSmsAuthenticator(
      AuthModels.AuthRepository repo,
      AuthModels.SmsVerifierPort smsVerifier,
      CustomerChannelPolicyValidator channelPolicyValidator,
      PasswordCredentialVerifier passwordVerifier) {
    this.repo = repo;
    this.smsVerifier = smsVerifier;
    this.channelPolicyValidator = channelPolicyValidator;
    this.passwordVerifier = passwordVerifier;
  }

  public PasswordSmsAuthenticator(AuthModels.AuthRepository repo, AuthModels.SmsVerifierPort smsVerifier) {
    this(repo, smsVerifier, new CustomerChannelPolicyValidator(repo), new PasswordCredentialVerifier());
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
    String ukey = cmd.credential("ukeySignature", cmd.ukeySignature());
    String qr = cmd.credential("qrTicket", cmd.qrTicket());
    String user = cmd.credential("username", cmd.username());
    return (ukey == null || ukey.isBlank())
        && (qr == null || qr.isBlank())
        && (user != null && !user.isBlank());
  }

  @Override
  public AuthenticatedPrincipal authenticate(AuthCommand cmd) {
    String username = cmd.credential("username", cmd.username());
    String password = cmd.credential("password", cmd.password());
    String smsCode = cmd.credential("smsCode", cmd.smsCode());

    AuthModels.SysUser user = repo.findUserByUsernameAndChannel(username, cmd.channel());
    if (user != null && !user.enabled()) {
      throw new BusinessException(err("AUTH_USER_LOCKED", "账号已被锁定或停用，请联系管理员解锁"));
    }
    if (!passwordVerifier.verify(user, password)) {
      throw new BusinessException(err("AUTH_BAD_CRED", "用户名或密码错误"));
    }
    channelPolicyValidator.validateChannelAndMode(
        cmd.channel(), user.customerCode(), MODE_CODE, cmd.requireCustomerChannelCheck());

    if (!smsVerifier.verify(username, smsCode)) {
      throw new BusinessException(err("AUTH_SMS_FAILED", "短信验证码或动态口令错误"));
    }
    return new AuthenticatedPrincipal(user, AuthModels.LoginMode.SMS_PWD, MODE_CODE, "账号密码+短信核验通过");
  }
}
