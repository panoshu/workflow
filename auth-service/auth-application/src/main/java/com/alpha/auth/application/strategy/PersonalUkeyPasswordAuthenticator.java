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
 * 个人账号 + 密码 + UKEY 签名认证策略。
 */
@Component
public class PersonalUkeyPasswordAuthenticator implements CredentialAuthenticator {

  public static final String MODE_CODE = AuthModels.LoginMode.UKEY_PWD.name();

  private final AuthModels.AuthRepository repo;
  private final AuthModels.UkeyVerifierPort ukeyVerifier;
  private final CustomerChannelPolicyValidator channelPolicyValidator;
  private final PasswordCredentialVerifier passwordVerifier;

  @Autowired
  public PersonalUkeyPasswordAuthenticator(
      AuthModels.AuthRepository repo,
      AuthModels.UkeyVerifierPort ukeyVerifier,
      CustomerChannelPolicyValidator channelPolicyValidator,
      PasswordCredentialVerifier passwordVerifier) {
    this.repo = repo;
    this.ukeyVerifier = ukeyVerifier;
    this.channelPolicyValidator = channelPolicyValidator;
    this.passwordVerifier = passwordVerifier;
  }

  public PersonalUkeyPasswordAuthenticator(
      AuthModels.AuthRepository repo, AuthModels.UkeyVerifierPort ukeyVerifier) {
    this(repo, ukeyVerifier, new CustomerChannelPolicyValidator(repo), new PasswordCredentialVerifier());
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
    String user = cmd.credential("username", cmd.username());
    return ukey != null && !ukey.isBlank() && user != null && !user.isBlank();
  }

  @Override
  public AuthenticatedPrincipal authenticate(AuthCommand cmd) {
    String username = cmd.credential("username", cmd.username());
    String password = cmd.credential("password", cmd.password());
    String ukeySig = cmd.credential("ukeySignature", cmd.ukeySignature());

    AuthModels.SysUser user = repo.findUserByUsernameAndChannel(username, cmd.channel());
    if (user != null && !user.enabled()) {
      throw new BusinessException(err("AUTH_USER_LOCKED", "账号已被锁定或停用，请联系管理员解锁"));
    }
    if (!passwordVerifier.verify(user, password)) {
      throw new BusinessException(err("AUTH_BAD_CRED", "用户名或密码错误"));
    }
    channelPolicyValidator.validateChannelAndMode(
        cmd.channel(), user.customerCode(), MODE_CODE, cmd.requireCustomerChannelCheck());

    if (!ukeyVerifier.verify(username, ukeySig)) {
      throw new BusinessException(err("AUTH_UKEY_FAILED", "个人 UKEY 验签失败"));
    }
    return new AuthenticatedPrincipal(user, AuthModels.LoginMode.UKEY_PWD, MODE_CODE, "个人UKEY验签通过");
  }
}
