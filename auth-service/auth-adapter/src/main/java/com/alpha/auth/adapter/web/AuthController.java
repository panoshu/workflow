package com.alpha.auth.adapter.web;

import com.alpha.auth.api.dto.AuthDtos;
import com.alpha.auth.application.service.AuthApplicationService;
import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.AuthSessionContext;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.auth.api.CheckPermission;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.web.api.ApiResult;
import com.alpha.core.web.api.WebError;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 认证与权限管理 REST 控制器。
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

  private final AuthApplicationService authService;
  private final AuthContextAccessor authContext;

  public AuthController(AuthApplicationService authService, AuthContextAccessor authContext) {
    this.authService = authService;
    this.authContext = authContext;
  }

  // ==================== 1. 登录、挑战恢复与扫码 ====================

  @PostMapping("/login")
  public ApiResult<AuthDtos.LoginResponse> login(@RequestBody AuthDtos.LoginRequest req) {
    return ApiResult.success(authService.login(req));
  }

  @PostMapping("/login/resume")
  public ApiResult<AuthDtos.LoginResponse> resumeLogin(@RequestBody AuthDtos.ResumeLoginRequest req) {
    return ApiResult.success(authService.resumeLogin(req));
  }

  @PostMapping("/challenges/face/callback")
  public ApiResult<Void> faceCallback(@RequestBody AuthDtos.FaceCallbackRequest req) {
    authService.handleFaceCallback(req);
    return ApiResult.success(null);
  }

  @PostMapping("/challenges/agreement/sign")
  public ApiResult<Void> signAgreement(@RequestBody AuthDtos.AgreementSignRequest req) {
    authService.signAgreement(req);
    return ApiResult.success(null);
  }

  @PostMapping("/qr/create")
  public ApiResult<AuthDtos.QrTicketResponse> createQr() {
    return ApiResult.success(authService.createQrTicket());
  }

  @PostMapping("/qr/confirm")
  public ApiResult<AuthDtos.QrTicketResponse> confirmQr(@RequestBody AuthDtos.QrConfirmRequest req) {
    return ApiResult.success(authService.confirmQrTicket(req));
  }

  // ==================== 2. 计划切换与网点二次登录 ====================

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

  // ==================== 3. 客户、计划、用户、角色权限管理 ====================

  @CheckPermission("SYS:CUSTOMER:OPEN")
  @PostMapping("/customers/open-channel")
  public ApiResult<Void> openChannel(@RequestBody AuthDtos.OpenCustomerChannelRequest req) {
    requireHqAdmin();
    authService.openCustomerChannel(req);
    return ApiResult.success(null);
  }

  @CheckPermission("SYS:CUSTOMER:OPEN")
  @PostMapping("/plans")
  public ApiResult<AuthDtos.PlanOption> createPlan(@RequestBody AuthDtos.CreatePlanRequest req) {
    requireHqAdmin();
    return ApiResult.success(authService.createPlan(req));
  }

  @CheckPermission("SYS:CUSTOMER:OPEN")
  @PostMapping("/operators")
  public ApiResult<AuthDtos.CreateOperatorResponse> createOperator(@RequestBody AuthDtos.CreateOperatorRequest req) {
    requireHqAdmin();
    return ApiResult.success(authService.createOperator(req));
  }

  @CheckPermission("SYS:CUSTOMER:OPEN")
  @PutMapping("/users/{userId}/status")
  public ApiResult<Void> updateUserStatus(
      @PathVariable String userId,
      @RequestBody AuthDtos.UserStatusUpdateRequest req) {
    requireHqAdmin();
    authService.updateUserStatus(userId, req);
    return ApiResult.success(null);
  }

  @CheckPermission("SYS:CUSTOMER:OPEN")
  @PutMapping("/users/{userId}/roles")
  public ApiResult<Void> replaceUserRoles(
      @PathVariable String userId,
      @RequestBody AuthDtos.GrantUserRoleRequest req) {
    requireHqAdmin();
    authService.replaceUserPlanRoles(userId, req);
    return ApiResult.success(null);
  }

  @CheckPermission("SYS:CUSTOMER:OPEN")
  @PutMapping("/roles/{roleCode}/permissions")
  public ApiResult<Void> replaceRolePermissions(
      @PathVariable String roleCode,
      @RequestBody AuthDtos.RolePermissionUpdateRequest req) {
    requireHqAdmin();
    authService.replaceRolePermissions(roleCode, req);
    return ApiResult.success(null);
  }

  @CheckPermission("SYS:CUSTOMER:OPEN")
  @PostMapping("/delegations")
  public ApiResult<String> grantDelegation(@RequestBody AuthDtos.GrantDelegationRequest req) {
    requireHqAdmin();
    return ApiResult.success(authService.grantDelegation(req));
  }

  @GetMapping("/check-plan-scope")
  public ApiResult<Void> checkPlanScope(@RequestParam("planCode") String planCode) {
    authContext.checkPlanScope(planCode);
    return ApiResult.success(null);
  }

  // ==================== 4. 登录轨迹与变更历史流水查询 ====================

  @CheckPermission("SYS:AUDIT:VIEW")
  @GetMapping("/audit/logins")
  public ApiResult<List<AuthDtos.LoginLogView>> listLoginLogs(
      @RequestParam(value = "limit", defaultValue = "50") int limit) {
    requireHqAdmin();
    return ApiResult.success(authService.listLoginLogs(limit));
  }

  @CheckPermission("SYS:AUDIT:VIEW")
  @GetMapping("/audit/changes")
  public ApiResult<List<AuthDtos.ChangeAuditLogView>> listChangeAudits(
      @RequestParam(value = "targetType", required = false) String targetType,
      @RequestParam(value = "limit", defaultValue = "50") int limit) {
    requireHqAdmin();
    return ApiResult.success(authService.listChangeAudits(targetType, limit));
  }

  private void requireHqAdmin() {
    AuthSessionContext ctx = authContext.requireAuthenticated();
    if (ctx.channel() != ChannelType.HQ) {
      throw new BusinessException(WebError.FORBIDDEN).withContext("reason", "仅总部运营(HQ)渠道允许执行管理与审计操作");
    }
  }
}
