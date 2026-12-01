package com.alpha.system.notice;

import com.alpha.system.api.SystemDtos;
import com.alpha.system.notice.spi.NoticeTargetMatcher;
import org.springframework.stereotype.Component;

/**
 * 渠道、运作模式与计划维度公告匹配器。
 */
@Component
public class ChannelAndPlanNoticeMatcher implements NoticeTargetMatcher {

  @Override
  public boolean matches(SystemDtos.NoticeView n, NoticeContext ctx) {
    if (!matchWildcard(n.targetChannel(), ctx.channel())) return false;
    if (!matchWildcard(n.targetOperationMode(), ctx.operationMode())) return false;
    return matchWildcard(n.targetPlanCode(), ctx.planCode());
  }

  private static boolean matchWildcard(String target, String actual) {
    if (target == null || target.isBlank() || "ALL".equalsIgnoreCase(target)) {
      return true;
    }
    return actual != null && target.equalsIgnoreCase(actual);
  }
}
