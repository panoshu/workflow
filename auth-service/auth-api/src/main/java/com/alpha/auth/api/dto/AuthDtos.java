package com.alpha.auth.api.dto;

import com.alpha.core.auth.api.ChannelType;

import java.time.Instant;
import java.util.List;
import java.util.Set;

public final class AuthDtos {
  private AuthDtos() {}

  public record LoginRequest(
      ChannelType channel,
      String username,
      String password,
      String smsCode,
      String ukeySignature
  ) {}

  public record LoginResponse(
      ChannelType channel,
      String tokenName,
      String tokenValue,
      String userId,
      String activePlanCode,
      List<PlanOption> availablePlans,
      List<MenuNode> menus,
      Set<String> permissions
  ) {}

  public record PlanOption(
      String planCode,
      String planName,
      String customerCode,
      String productCode,
      String operationMode,
      String accountManagerCode,
      boolean delegated,
      String delegatedFromPlan
  ) {}

  public record MenuNode(
      String menuCode,
      String menuName,
      String path,
      String operationMode,
      String permissionCode
  ) {}

  public record SwitchPlanRequest(String planCode) {}

  public record SecondaryLoginRequest(
      String operatorUsername,
      String password,
      String smsCode,
      String ukeySignature,
      String targetPlanCode
  ) {}

  public record OpenCustomerChannelRequest(
      String customerCode,
      boolean internetEnabled,
      boolean branchEnabled,
      Set<String> allowedLoginModes
  ) {}

  public record GrantDelegationRequest(
      String sourcePlanCode,
      String targetType,
      String targetId,
      Set<String> bizTypes,
      Instant validFrom,
      Instant validTo
  ) {}

  public record DelegationCheckResponse(boolean allowed, String reason) {}
}
