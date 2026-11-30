package com.alpha.auth.adapter.web;

import com.alpha.auth.api.client.AuthInternalClient;
import com.alpha.auth.api.dto.AuthDtos;
import com.alpha.auth.application.service.AuthApplicationService;
import com.alpha.core.web.api.ApiResult;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthInternalController implements AuthInternalClient {

  private final AuthApplicationService authService;

  public AuthInternalController(AuthApplicationService authService) {
    this.authService = authService;
  }

  @Override
  public ApiResult<AuthDtos.DelegationCheckResponse> checkDelegation(
      String userId, String sourcePlanCode, String targetPlanCode, String bizType) {
    return ApiResult.success(authService.checkDelegation(userId, sourcePlanCode, targetPlanCode, bizType));
  }
}
