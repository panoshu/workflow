package com.alpha.auth.infrastructure;

import com.alpha.auth.domain.model.AuthModels;
import com.alpha.system.api.SystemDtos;
import com.alpha.system.api.VerificationCodeClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 短信验证码核验适配器（单一职责）：
 * <p>生产默认委托 {@code system-service} 的 {@link VerificationCodeClient} 核销（fail-closed）；
 * 仅当显式关闭远程校验（{@code alpha.auth.remote-verify-code.enabled=false}，如独立集成测试）时启用本地测试码。
 */
@Component
public class RemoteSmsVerifierAdapter implements AuthModels.SmsVerifierPort {

  private static final Logger log = LoggerFactory.getLogger(RemoteSmsVerifierAdapter.class);

  private final VerificationCodeClient verifyCodeClient;
  private final boolean remoteVerifyEnabled;

  @Autowired
  public RemoteSmsVerifierAdapter(
      ObjectProvider<VerificationCodeClient> verifyCodeClientProvider,
      @Value("${alpha.auth.remote-verify-code.enabled:true}") boolean remoteVerifyEnabled) {
    this.verifyCodeClient =
        verifyCodeClientProvider != null ? verifyCodeClientProvider.getIfAvailable() : null;
    this.remoteVerifyEnabled = remoteVerifyEnabled;
  }

  @Override
  public boolean verify(String username, String smsCode) {
    if (smsCode == null || smsCode.isBlank()) {
      return false;
    }
    if (remoteVerifyEnabled) {
      if (verifyCodeClient == null) {
        log.error("验证码校验服务 VerificationCodeClient 未就绪，fail-closed 拒绝: user={}", username);
        return false;
      }
      try {
        var res =
            verifyCodeClient.verify(
                new SystemDtos.VerifyCodeCheckRequest("LOGIN", username, smsCode, true));
        SystemDtos.VerifyCodeCheckResponse check = res != null ? res.orElse(null) : null;
        return check != null && check.passed();
      } catch (Exception ex) {
        log.warn("调用 system-service 验证码校验异常，fail-closed 拒绝放行: user={}, err={}",
            username, ex.getMessage());
        return false;
      }
    }
    return "123456".equals(smsCode);
  }
}
