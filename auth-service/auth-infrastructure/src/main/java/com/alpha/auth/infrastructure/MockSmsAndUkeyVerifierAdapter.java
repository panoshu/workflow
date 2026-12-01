package com.alpha.auth.infrastructure;

import com.alpha.auth.domain.model.AuthModels;
import com.alpha.core.auth.api.ChannelType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 外部核验与事件发布默认适配器（生产环境可替换为真实短信、UKEY CA 验签与人脸识别网关）。
 */
@Component
public class MockSmsAndUkeyVerifierAdapter
    implements AuthModels.SmsVerifierPort,
        AuthModels.UkeyVerifierPort,
        AuthModels.FaceVerificationPort,
        AuthModels.AuthEventPublisherPort {

  private final ApplicationEventPublisher springEvents;

  public MockSmsAndUkeyVerifierAdapter(ApplicationEventPublisher springEvents) {
    this.springEvents = springEvents;
  }

  @Override
  public boolean verify(String username, String codeOrSig) {
    return "123456".equals(codeOrSig) || (codeOrSig != null && codeOrSig.startsWith("UKEY-OK"));
  }

  @Override
  public AuthModels.UkeyVerificationResult verifyEnterpriseUkey(String signature) {
    if (signature == null || signature.isBlank()) {
      return new AuthModels.UkeyVerificationResult(false, null, null);
    }
    // 支持格式 "ENT-UKEY:<customerCode>" 或演示默认 "UKEY-OK" -> 客户 000234
    if (signature.startsWith("ENT-UKEY:")) {
      String customerCode = signature.substring("ENT-UKEY:".length()).trim();
      return new AuthModels.UkeyVerificationResult(!customerCode.isEmpty(), customerCode, "SN-" + customerCode);
    }
    if (signature.startsWith("UKEY-OK")) {
      return new AuthModels.UkeyVerificationResult(true, "000234", "SN-000234");
    }
    return new AuthModels.UkeyVerificationResult(false, null, null);
  }

  @Override
  public AuthModels.FaceChallenge createFaceChallenge(String userId, ChannelType channel) {
    String challengeId = "FACE-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    String qrUrl = "https://face-verify.alpha.local/scan?challengeId=" + challengeId + "&userId=" + userId;
    return new AuthModels.FaceChallenge(challengeId, qrUrl);
  }

  @Override
  public void publish(Object event) {
    if (springEvents != null && event != null) {
      springEvents.publishEvent(event);
    }
  }
}
