package com.alpha.kernel.starter;

import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.AuthSessionContext;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.kernel.application.port.OperatorContextPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * 当业务服务引入 auth-sdk-starter 时，自动将 Sa-Token 渠道会话上下文桥接到 Kernel 的 OperatorContextPort：
 * - 网点二次登录同时记录柜员与经办人（tellerId:operatorId）
 * - 互联网/总部渠道返回 operatorId 或 loginUserId
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(AuthContextAccessor.class)
public class AuthOperatorContextConfiguration {

  @Bean
  @Primary
  @ConditionalOnBean(AuthContextAccessor.class)
  public OperatorContextPort authSdkOperatorContextPort(AuthContextAccessor authContextAccessor) {
    return () -> authContextAccessor.current()
        .map(ctx -> formatOperator(ctx))
        .orElse("SYSTEM");
  }

  private static String formatOperator(AuthSessionContext ctx) {
    if (ctx.channel() == ChannelType.BRANCH && ctx.operatorId() != null) {
      return ctx.tellerId() + ":" + ctx.operatorId();
    }
    return ctx.operatorId() != null ? ctx.operatorId() : ctx.loginUserId();
  }
}
