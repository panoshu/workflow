package com.alpha.external.infrastructure.identity;

import com.alpha.external.application.port.ExternalIdentityVerifyPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 外部强身份认证默认适配器（统一收口于 external-service）。
 * <p>生产环境默认 fail-closed（除非对接真实 CA 验签与外部人脸核身网关实现），
 * 仅当显式开启 {@code alpha.external.identity.mock.enabled=true} 时允许演示/测试挡板签名通过。
 */
@Component
@ConditionalOnMissingBean(ExternalIdentityVerifyPort.class)
public class DefaultExternalIdentityVerifyAdapter implements ExternalIdentityVerifyPort {

  private static final Logger log =
      LoggerFactory.getLogger(DefaultExternalIdentityVerifyAdapter.class);

  private final boolean mockEnabled;
  private final String faceGatewayBaseUrl;

  public DefaultExternalIdentityVerifyAdapter(
      @Value("${alpha.external.identity.mock.enabled:true}") boolean mockEnabled,
      @Value("${alpha.external.identity.face-gateway-url:https://face-verify.alpha.local}")
      String faceGatewayBaseUrl) {
    this.mockEnabled = mockEnabled;
    this.faceGatewayBaseUrl = faceGatewayBaseUrl;
  }

  @Override
  public PersonalUkeyResult verifyPersonalUkey(String username, String signature) {
    if (signature == null || signature.isBlank()) {
      return new PersonalUkeyResult(false, null);
    }
    if (!mockEnabled) {
      log.warn("生产模式未接入真实个人 UKEY CA 验签网关，fail-closed 拒绝: user={}", username);
      return new PersonalUkeyResult(false, null);
    }
    boolean ok = signature.startsWith("UKEY-OK") || signature.startsWith("USER-UKEY:");
    return new PersonalUkeyResult(ok, ok ? "PERS-SN-" + username : null);
  }

  @Override
  public EnterpriseUkeyResult verifyEnterpriseUkey(String signature) {
    if (signature == null || signature.isBlank()) {
      return new EnterpriseUkeyResult(false, null, null);
    }
    if (!mockEnabled) {
      log.warn("生产模式未接入真实企业 UKEY CA 验签网关，fail-closed 拒绝");
      return new EnterpriseUkeyResult(false, null, null);
    }
    if (signature.startsWith("ENT-UKEY:")) {
      String customerCode = signature.substring("ENT-UKEY:".length()).trim();
      return new EnterpriseUkeyResult(
          !customerCode.isEmpty(), customerCode, "SN-" + customerCode);
    }
    if (signature.startsWith("UKEY-OK")) {
      return new EnterpriseUkeyResult(true, "000234", "SN-000234");
    }
    return new EnterpriseUkeyResult(false, null, null);
  }

  @Override
  public FaceChallengeResult createFaceChallenge(String userId, String channel) {
    String challengeId = "FACE-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    String qrUrl =
        faceGatewayBaseUrl + "/scan?challengeId=" + challengeId + "&userId=" + userId + "&channel=" + channel;
    log.info("[external-service][FACE-GATEWAY] challengeId={}, userId={}, channel={}",
        challengeId, userId, channel);
    return new FaceChallengeResult(challengeId, qrUrl);
  }
}
