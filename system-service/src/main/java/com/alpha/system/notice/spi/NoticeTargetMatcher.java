package com.alpha.system.notice.spi;

import com.alpha.system.api.SystemDtos;

/**
 * 公告投放范围规约接口（Specification Pattern，开闭原则：新增投放维度无需修改 NoticeService）。
 */
public interface NoticeTargetMatcher {

  boolean matches(SystemDtos.NoticeView notice, NoticeContext context);

  record NoticeContext(String userId, String channel, String operationMode, String planCode) {
  }
}
