package com.alpha.core.auth.api;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * 统一认证会话上下文（屏蔽 Sa-Token 底层细节，携带完整用户与选定计划的业务要素）。
 */
public record AuthSessionContext(
    ChannelType channel,
    String loginUserId,
    String operatorId,
    String tellerId,
    String activePlanCode,
    List<String> delegatedPlanCodes,
    Instant secondaryExpiresAt,
    String customerCode,
    String productCode,
    String operationMode,
    String accountManagerCode,
    boolean delegated,
    String delegatedFromPlan,
    Set<String> eligibleBizTypes
) {
  /**
   * 兼容 7 参数构造器
   */
  public AuthSessionContext(
      ChannelType channel,
      String loginUserId,
      String operatorId,
      String tellerId,
      String activePlanCode,
      List<String> delegatedPlanCodes,
      Instant secondaryExpiresAt) {
    this(channel, loginUserId, operatorId, tellerId, activePlanCode,
        delegatedPlanCodes, secondaryExpiresAt,
        null, null, null, null, false, null, Set.of());
  }

  public boolean isPlanAllowed(String targetPlanCode) {
    if (targetPlanCode == null || targetPlanCode.isBlank()) {
      return true;
    }
    if (targetPlanCode.equals(activePlanCode)) {
      return true;
    }
    return delegatedPlanCodes != null && delegatedPlanCodes.contains(targetPlanCode);
  }

  public boolean isBizTypeAllowed(String bizType) {
    if (bizType == null || bizType.isBlank() || eligibleBizTypes == null || eligibleBizTypes.isEmpty()) {
      return true;
    }
    return eligibleBizTypes.contains(bizType);
  }

  public String auditOperatorId() {
    if (channel == ChannelType.BRANCH && tellerId != null && operatorId != null) {
      return tellerId + ":" + operatorId;
    }
    return operatorId != null ? operatorId : loginUserId;
  }
}
