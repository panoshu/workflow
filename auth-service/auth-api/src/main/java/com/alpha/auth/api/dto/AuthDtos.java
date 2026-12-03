package com.alpha.auth.api.dto;

import com.alpha.core.auth.api.ChannelType;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 认证与权限服务 API DTO 契约。
 */
public final class AuthDtos {
  private AuthDtos() {
  }

  /**
   * 统一登录请求：支持 SMS_PWD、UKEY_PWD、ENTERPRISE_UKEY_MOBILE、QR_CODE 多种凭据模式。
   */
  public record LoginRequest(
      ChannelType channel,
      String loginMode,
      String username,
      String password,
      String smsCode,
      String ukeySignature,
      String mobile,
      String qrTicket,
      Map<String, Object> credentials
  ) {
    public LoginRequest(
        ChannelType channel, String loginMode, String username, String password,
        String smsCode, String ukeySignature, String mobile, String qrTicket) {
      this(channel, loginMode, username, password, smsCode, ukeySignature, mobile, qrTicket, Map.of());
    }
  }

  /**
   * 统一登录/切换计划响应：当被登录检查点插槽拦截时 status=CHALLENGE_REQUIRED 并返回 preAuthToken。
   */
  public record LoginResponse(
      String status,
      String preAuthToken,
      String challengeType,
      Map<String, Object> challengeData,
      ChannelType channel,
      String tokenName,
      String tokenValue,
      String userId,
      String activePlanCode,
      List<PlanOption> availablePlans,
      List<MenuNode> menus,
      Set<String> permissions
  ) {
    /**
     * 兼容旧版直接签发成功态构造
     */
    public static LoginResponse success(
        ChannelType channel, String tokenName, String tokenValue, String userId,
        String activePlanCode, List<PlanOption> availablePlans, List<MenuNode> menus, Set<String> permissions) {
      return new LoginResponse(
          "SUCCESS", null, null, Map.of(),
          channel, tokenName, tokenValue, userId, activePlanCode, availablePlans, menus, permissions);
    }

    /**
     * 检查点插槽挂起响应（未签发正式 Token）
     */
    public static LoginResponse challenge(
        ChannelType channel, String preAuthToken, String challengeType, Map<String, Object> challengeData) {
      return new LoginResponse(
          "CHALLENGE_REQUIRED", preAuthToken, challengeType, challengeData,
          channel, null, null, null, null, List.of(), List.of(), Set.of());
    }
  }

  public record PlanOption(
      String planCode,
      String planName,
      String customerCode,
      String productCode,
      String operationMode,
      String accountManagerCode,
      boolean delegated,
      String delegatedFromPlan
  ) {
  }

  public record MenuNode(
      String menuCode,
      String menuName,
      String path,
      String operationMode,
      String permissionCode
  ) {
  }

  public record SwitchPlanRequest(String planCode) {
  }

  /**
   * 网点二次认证请求：同样支持经办人账号密码短信、企业UKEY+手机号、扫码确认三种模式。
   */
  public record SecondaryLoginRequest(
      String loginMode,
      String operatorUsername,
      String password,
      String smsCode,
      String ukeySignature,
      String mobile,
      String qrTicket,
      String targetPlanCode,
      Map<String, Object> credentials
  ) {
    public SecondaryLoginRequest(
        String loginMode, String operatorUsername, String password, String smsCode,
        String ukeySignature, String mobile, String qrTicket, String targetPlanCode) {
      this(loginMode, operatorUsername, password, smsCode, ukeySignature, mobile, qrTicket, targetPlanCode, Map.of());
    }
  }

  public record ResumeLoginRequest(String preAuthToken) {
  }

  public record FaceCallbackRequest(String preAuthToken, String challengeId, boolean passed, String reason) {
  }

  public record AgreementSignRequest(String preAuthToken, String agreementVersion) {
  }

  public record QrConfirmRequest(String qrTicket, String username) {
  }

  public record QrTicketResponse(String qrTicket, String qrUrl, String status) {
  }

  public record OpenCustomerChannelRequest(
      String customerCode,
      boolean internetEnabled,
      boolean branchEnabled,
      Set<String> allowedLoginModes
  ) {
  }

  public record CreatePlanRequest(
      String planCode,
      String planName,
      String customerCode,
      String productCode,
      String operationMode,
      String accountManagerCode
  ) {
  }

  public record CreateOperatorRequest(
      String username,
      String password,
      String customerCode,
      String mobile,
      List<String> planCodes,
      String roleCode
  ) {
  }

  public record CreateOperatorResponse(
      String userId,
      String username,
      String customerCode,
      List<String> boundPlans
  ) {
  }

  public record UserStatusUpdateRequest(boolean enabled, String remark) {
  }

  public record GrantUserRoleRequest(String planCode, Set<String> roleCodes, String remark) {
  }

  public record RolePermissionUpdateRequest(Set<String> permissionCodes, String remark) {
  }

  public record GrantDelegationRequest(
      String sourcePlanCode,
      String targetType,
      String targetId,
      Set<String> bizTypes,
      Instant validFrom,
      Instant validTo
  ) {
  }

  public record DelegationCheckResponse(boolean allowed, String reason) {
  }

  public record LoginLogView(
      String loginTraceId,
      String channel,
      String loginMode,
      String userId,
      String usernameOrMobile,
      String customerCode,
      String stepTrace,
      String resultStatus,
      String failureReason,
      Instant occurredAt
  ) {
  }

  public record ChangeAuditLogView(
      String auditId,
      String targetType,
      String targetId,
      String action,
      String operatorId,
      String beforeJson,
      String afterJson,
      String remark,
      Instant occurredAt
  ) {
  }
}
