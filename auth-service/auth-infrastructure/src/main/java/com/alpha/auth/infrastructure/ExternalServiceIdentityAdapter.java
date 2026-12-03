package com.alpha.auth.infrastructure;

import com.alpha.auth.domain.model.AuthModels;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.web.api.ApiResult;
import com.alpha.external.api.ExternalIdentityVerifyApi;
import com.alpha.external.api.dto.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Component;

/**
 * 外部强身份认证统一适配器（UKEY 验签 + 人脸核身）：
 * <p>严格遵循“所有外部接口调用收口于 external-service”的架构规范，
 * 通过 {@link ExternalIdentityVerifyApi}（@HttpExchange）调用 external-service，异常时 fail-closed。
 */
@Component
@ConditionalOnBean(ExternalIdentityVerifyApi.class)
public class ExternalServiceIdentityAdapter
    implements AuthModels.UkeyVerifierPort, AuthModels.FaceVerificationPort {

  private static final Logger log = LoggerFactory.getLogger(ExternalServiceIdentityAdapter.class);

  private final ExternalIdentityVerifyApi identityApi;

  public ExternalServiceIdentityAdapter(ExternalIdentityVerifyApi identityApi) {
    this.identityApi = identityApi;
  }

  @Override
  public boolean verify(String username, String signature) {
    if (signature == null || signature.isBlank()) {
      return false;
    }
    try {
      ApiResult<PersonalUkeyVerifyRespDTO> res =
          identityApi.verifyPersonalUkey(new PersonalUkeyVerifyReqDTO(username, signature));
      return res != null && res.isSuccess() && res.data() != null && res.data().valid();
    } catch (Exception ex) {
      log.warn("调用 external-service 个人 UKEY 验签异常，fail-closed 拒绝: user={}, err={}",
          username, ex.getMessage());
      return false;
    }
  }

  @Override
  public AuthModels.UkeyVerificationResult verifyEnterpriseUkey(String signature) {
    if (signature == null || signature.isBlank()) {
      return new AuthModels.UkeyVerificationResult(false, null, null);
    }
    try {
      ApiResult<EnterpriseUkeyVerifyRespDTO> res =
          identityApi.verifyEnterpriseUkey(new EnterpriseUkeyVerifyReqDTO(signature));
      if (res == null || !res.isSuccess() || res.data() == null) {
        return new AuthModels.UkeyVerificationResult(false, null, null);
      }
      EnterpriseUkeyVerifyRespDTO data = res.data();
      return new AuthModels.UkeyVerificationResult(
          data.valid(), data.customerCode(), data.serialNo());
    } catch (Exception ex) {
      log.warn("调用 external-service 企业 UKEY 验签异常，fail-closed 拒绝: err={}", ex.getMessage());
      return new AuthModels.UkeyVerificationResult(false, null, null);
    }
  }

  @Override
  public AuthModels.FaceChallenge createFaceChallenge(String userId, ChannelType channel) {
    ApiResult<FaceChallengeDTO> res =
        identityApi.createFaceChallenge(
            new FaceChallengeReqDTO(userId, channel != null ? channel.name() : "INTERNET"));
    if (res == null || !res.isSuccess() || res.data() == null) {
      throw new IllegalStateException("调用 external-service 创建人脸核身挑战失败");
    }
    return new AuthModels.FaceChallenge(res.data().challengeId(), res.data().qrCodeUrl());
  }
}
