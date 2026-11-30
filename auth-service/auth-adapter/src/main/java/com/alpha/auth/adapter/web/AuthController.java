package com.alpha.auth.adapter.web;

import com.alpha.auth.api.dto.AuthDtos;
import com.alpha.auth.application.service.AuthApplicationService;
import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.web.api.ApiResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

  private final AuthApplicationService authService;
  private final AuthContextAccessor authContext;

  public AuthController(AuthApplicationService authService, AuthContextAccessor authContext) {
    this.authService = authService;
    this.authContext = authContext;
  }

  @PostMapping("/login")
  public ApiResult<AuthDtos.LoginResponse> login(@RequestBody AuthDtos.LoginRequest req) {
    return ApiResult.success(authService.login(req));
  }

  @PostMapping("/switch-plan")
  public ApiResult<AuthDtos.LoginResponse> switchPlan(
      @RequestHeader("X-Channel") ChannelType channel,
      @RequestBody AuthDtos.SwitchPlanRequest req) {
    return ApiResult.success(authService.switchPlan(channel, req.planCode()));
  }

  @PostMapping("/exit-plan")
  public ApiResult<AuthDtos.LoginResponse> exitPlan(@RequestHeader("X-Channel") ChannelType channel) {
    return ApiResult.success(authService.exitPlan(channel));
  }

  @PostMapping("/branch/secondary-login")
  public ApiResult<AuthDtos.LoginResponse> secondaryLogin(@RequestBody AuthDtos.SecondaryLoginRequest req) {
    return ApiResult.success(authService.secondaryLoginBranch(req));
  }

  @PostMapping("/customers/open-channel")
  public ApiResult<Void> openChannel(@RequestBody AuthDtos.OpenCustomerChannelRequest req) {
    authService.openCustomerChannel(req);
    return ApiResult.success(null);
  }

  @PostMapping("/delegations")
  public ApiResult<String> grantDelegation(@RequestBody AuthDtos.GrantDelegationRequest req) {
    return ApiResult.success(authService.grantDelegation(req));
  }

  @GetMapping("/check-plan-scope")
  public ApiResult<Void> checkPlanScope(@RequestParam("planCode") String planCode) {
    authContext.checkPlanScope(planCode);
    return ApiResult.success(null);
  }
}
