package com.alpha.external.adapter.web;

import com.alpha.core.web.api.ApiResult;
import com.alpha.external.api.ExternalIdentityVerifyApi;
import com.alpha.external.api.dto.*;
import com.alpha.external.application.port.ExternalIdentityVerifyPort;
import com.alpha.external.application.service.ExternalIdentityVerifyService;
import org.springframework.web.bind.annotation.RestController;

/**
 * 外部强身份认证（UKEY 验签与人脸核身）统一控制器。
 */
@RestController
public class ExternalIdentityVerifyController implements ExternalIdentityVerifyApi {

  private final ExternalIdentityVerifyService identityService;

  public ExternalIdentityVerifyController(ExternalIdentityVerifyService identityService) {
    this.identityService = identityService;
  }

  @Override
  public ApiResult<PersonalUkeyVerifyRespDTO> verifyPersonalUkey(PersonalUkeyVerifyReqDTO request) {
    ExternalIdentityVerifyPort.PersonalUkeyResult res =
        identityService.verifyPersonalUkey(request.username(), request.signature());
    return ApiResult.success(new PersonalUkeyVerifyRespDTO(res.valid(), res.serialNo()));
  }

  @Override
  public ApiResult<EnterpriseUkeyVerifyRespDTO> verifyEnterpriseUkey(
      EnterpriseUkeyVerifyReqDTO request) {
    ExternalIdentityVerifyPort.EnterpriseUkeyResult res =
        identityService.verifyEnterpriseUkey(request.signature());
    return ApiResult.success(
        new EnterpriseUkeyVerifyRespDTO(res.valid(), res.customerCode(), res.serialNo()));
  }

  @Override
  public ApiResult<FaceChallengeDTO> createFaceChallenge(FaceChallengeReqDTO request) {
    ExternalIdentityVerifyPort.FaceChallengeResult res =
        identityService.createFaceChallenge(request.userId(), request.channel());
    return ApiResult.success(new FaceChallengeDTO(res.challengeId(), res.qrCodeUrl()));
  }
}
