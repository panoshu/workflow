package com.alpha.auth.api.client;

import com.alpha.auth.api.dto.AuthDtos;
import com.alpha.core.web.api.ApiResult;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

@HttpExchange("/api/v1/internal/auth")
public interface AuthInternalClient {

  @GetExchange("/delegations/check")
  ApiResult<AuthDtos.DelegationCheckResponse> checkDelegation(
      @RequestParam("userId") String userId,
      @RequestParam("sourcePlanCode") String sourcePlanCode,
      @RequestParam("targetPlanCode") String targetPlanCode,
      @RequestParam("bizType") String bizType);
}
