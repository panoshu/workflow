package com.alpha.external.application.port;

/**
 * 外部强身份认证（UKEY 验签与外部人脸核身）调用端口。
 */
public interface ExternalIdentityVerifyPort {

  PersonalUkeyResult verifyPersonalUkey(String username, String signature);

  EnterpriseUkeyResult verifyEnterpriseUkey(String signature);

  FaceChallengeResult createFaceChallenge(String userId, String channel);

  record PersonalUkeyResult(boolean valid, String serialNo) {
  }

  record EnterpriseUkeyResult(boolean valid, String customerCode, String serialNo) {
  }

  record FaceChallengeResult(String challengeId, String qrCodeUrl) {
  }
}
