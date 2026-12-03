package com.alpha.auth.infrastructure;

import com.alpha.auth.domain.model.AuthModels;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.UUID;

/**
 * 强身份认证本地开发/独立测试兜底适配器：
 * <p>仅当未装配 {@link ExternalServiceIdentityAdapter}（如无 Web/Feign 的独立单元测试）时生效，
 * 且受 {@code alpha.auth.dev-mock-identity.enabled} 开关控制（默认关闭，防止测试后门误入生产）。
 */
@Configuration(proxyBeanMethods = false)
public class DevMockIdentityFallbackAdapter {

  @Bean
  @ConditionalOnMissingBean(AuthModels.UkeyVerifierPort.class)
  public AuthModels.UkeyVerifierPort fallbackUkeyVerifierPort(
      @Value("${alpha.auth.dev-mock-identity.enabled:false}") boolean devMockEnabled) {
    return new AuthModels.UkeyVerifierPort() {
      @Override
      public boolean verify(String username, String signature) {
        return devMockEnabled
            && signature != null
            && (signature.startsWith("UKEY-OK") || signature.startsWith("USER-UKEY:"));
      }

      @Override
      public AuthModels.UkeyVerificationResult verifyEnterpriseUkey(String signature) {
        if (!devMockEnabled || signature == null || signature.isBlank()) {
          return new AuthModels.UkeyVerificationResult(false, null, null);
        }
        if (signature.startsWith("ENT-UKEY:")) {
          String customerCode = signature.substring("ENT-UKEY:".length()).trim();
          return new AuthModels.UkeyVerificationResult(
              !customerCode.isEmpty(), customerCode, "SN-" + customerCode);
        }
        if (signature.startsWith("UKEY-OK")) {
          return new AuthModels.UkeyVerificationResult(true, "000234", "SN-000234");
        }
        return new AuthModels.UkeyVerificationResult(false, null, null);
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(AuthModels.FaceVerificationPort.class)
  public AuthModels.FaceVerificationPort fallbackFaceVerificationPort() {
    return (userId, channel) -> {
      String challengeId = "FACE-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
      return new AuthModels.FaceChallenge(
          challengeId, "https://face-verify.alpha.local/scan?challengeId=" + challengeId + "&userId=" + userId);
    };
  }
}
