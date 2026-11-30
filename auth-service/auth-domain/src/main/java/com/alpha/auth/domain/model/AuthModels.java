package com.alpha.auth.domain.model;

import com.alpha.core.auth.api.ChannelType;

import java.time.Instant;
import java.util.List;
import java.util.Set;

public final class AuthModels {
  private AuthModels() {}

  public record SysUser(
      String userId,
      String username,
      String passwordHash,
      ChannelType channel,
      String customerCode,
      boolean enabled
  ) {}

  public record PlanMetadata(
      String planCode,
      String planName,
      String customerCode,
      String productCode,
      String operationMode,
      String accountManagerCode
  ) {}

  public record CustomerChannelConfig(
      String customerCode,
      boolean internetEnabled,
      boolean branchEnabled,
      Set<String> allowedLoginModes
  ) {}

  public record SysMenu(
      String menuCode,
      String menuName,
      String path,
      ChannelType channel,
      String operationMode,
      String permissionCode,
      boolean planRequired
  ) {}

  public record BizDelegation(
      String delegationId,
      String sourcePlanCode,
      String targetType,
      String targetId,
      Set<String> bizTypes,
      Instant validFrom,
      Instant validTo
  ) {
    public boolean isActiveAt(Instant now) {
      return !now.isBefore(validFrom) && !now.isAfter(validTo);
    }
  }

  public record PlanBizRule(
      String ruleId,
      String matchDimension, // OPERATION_MODE | ACCOUNT_MANAGER | PRODUCT | CUSTOMER | PLAN_OVERRIDE
      String matchValue,
      Set<String> allowBizTypes,
      Set<String> denyBizTypes
  ) {}

  public interface SmsVerifierPort {
    boolean verify(String username, String smsCode);
  }

  public interface UkeyVerifierPort {
    boolean verify(String username, String signature);
  }

  public interface AuthRepository {
    SysUser findUserByUsernameAndChannel(String username, ChannelType channel);
    CustomerChannelConfig findCustomerConfig(String customerCode);
    void saveCustomerConfig(CustomerChannelConfig cfg);
    PlanMetadata findPlan(String planCode);
    List<PlanMetadata> findAllPlans();
    List<PlanMetadata> findDirectPlansForUser(String userId);
    List<SysMenu> findMenusByChannel(ChannelType channel);
    Set<String> findUserPermissionsOnPlan(String userId, String planCode);
    Set<String> findUserRolesOnPlan(String userId, String planCode);
    List<PlanBizRule> findAllPlanBizRules();
    void saveDelegation(BizDelegation delegation);
    List<BizDelegation> findActiveDelegationsForUser(String userId, String currentPlanCode, Instant now);
  }
}
