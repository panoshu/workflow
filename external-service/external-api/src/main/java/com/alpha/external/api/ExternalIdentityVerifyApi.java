package com.alpha.external.api;

import com.alpha.core.web.api.ApiResult;
import com.alpha.external.api.dto.*;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/**
 * 外部强身份认证（UKEY 验签、外部人脸核身）统一接口契约：
 * <p>严格遵循“所有外部接口调用收口于 external-service”的架构规范，auth-service 通过 @HttpExchange 调用。
 */
@HttpExchange("/api/v1/external/identity")
public interface ExternalIdentityVerifyApi {

  @PostExchange("/ukey/personal/verify")
  ApiResult<PersonalUkeyVerifyRespDTO> verifyPersonalUkey(
      @RequestBody PersonalUkeyVerifyReqDTO request);

  @PostExchange("/ukey/enterprise/verify")
  ApiResult<EnterpriseUkeyVerifyRespDTO> verifyEnterpriseUkey(
      @RequestBody EnterpriseUkeyVerifyReqDTO request);

  @PostExchange("/face/challenge")
  ApiResult<FaceChallengeDTO> createFaceChallenge(
      @RequestBody FaceChallengeReqDTO request);
}
