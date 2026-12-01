package com.alpha.core.auth.api;

import java.time.Instant;
import java.util.List;

/**
 * 统一认证会话上下文（屏蔽 Sa-Token 底层细节）。
 */
public record AuthSessionContext(
    ChannelType channel,
    String loginUserId,
    String operatorId,
    String tellerId,
    String activePlanCode,
    List<String> delegatedPlanCodes,
    Instant secondaryExpiresAt
) {
  public boolean isPlanAllowed(String targetPlanCode) {
    if (targetPlanCode == null || targetPlanCode.isBlank()) {
      return true;
    }
    if (targetPlanCode.equals(activePlanCode)) {
      return true;
    }
    return delegatedPlanCodes != null && delegatedPlanCodes.contains(targetPlanCode);
  }
  public String auditOperatorId() {
    if (channel == ChannelType.BRANCH && tellerId != null && operatorId != null) {
      return tellerId + ":" + operatorId;
    }
    return operatorId != null ? operatorId : loginUserId;
  }
}
