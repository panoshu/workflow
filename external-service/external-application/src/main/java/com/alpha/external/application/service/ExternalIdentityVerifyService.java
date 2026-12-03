package com.alpha.external.application.service;

import com.alpha.external.application.port.ExternalIdentityVerifyPort;
import org.springframework.stereotype.Service;

/**
 * 外部强身份认证应用服务（统一收口个人/企业 UKEY 验签与外部人脸识别网关调用）。
 */
@Service
public class ExternalIdentityVerifyService {

  private final ExternalIdentityVerifyPort port;

  public ExternalIdentityVerifyService(ExternalIdentityVerifyPort port) {
    this.port = port;
  }

  public ExternalIdentityVerifyPort.PersonalUkeyResult verifyPersonalUkey(
      String username, String signature) {
    return port.verifyPersonalUkey(username, signature);
  }

  public ExternalIdentityVerifyPort.EnterpriseUkeyResult verifyEnterpriseUkey(String signature) {
    return port.verifyEnterpriseUkey(signature);
  }

  public ExternalIdentityVerifyPort.FaceChallengeResult createFaceChallenge(
      String userId, String channel) {
    return port.createFaceChallenge(userId, channel);
  }
}
