package com.alpha.auth.domain.model;

import com.alpha.core.auth.api.ChannelType;

/**
 * 可扩展凭据认证策略接口（开闭原则：新增登录方式只需新增实现 Bean，无需修改主编排流程）。
 */
public interface CredentialAuthenticator {

  /** 凭据认证命令 */
  record AuthCommand(
      ChannelType channel,
      AuthModels.LoginMode explicitMode,
      String username,
      String password,
      String smsCode,
      String ukeySignature,
      String mobile,
      String qrTicket,
      boolean requireCustomerChannelCheck
  ) {}

  /** 凭据认证通过后的主体上下文 */
  record AuthenticatedPrincipal(
      AuthModels.SysUser user,
      AuthModels.LoginMode mode,
      String traceDetail
  ) {}

  /** 是否支持当前请求模式 */
  boolean supports(AuthCommand command);

  /** 执行凭据核验，失败抛出 BusinessException */
  AuthenticatedPrincipal authenticate(AuthCommand command);
}
