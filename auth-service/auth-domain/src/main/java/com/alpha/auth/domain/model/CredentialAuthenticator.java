package com.alpha.auth.domain.model;

import com.alpha.core.auth.api.ChannelType;

import java.util.Map;

/**
 * 可扩展凭据认证策略接口（开闭原则：新增登录方式只需新增实现 Bean 并声明 {@link #modeCode()}，无需修改主编排流程）。
 */
public interface CredentialAuthenticator {

  /**
   * 策略唯一模式编码（如 SMS_PWD / UKEY_PWD / ENTERPRISE_UKEY_MOBILE / QR_CODE / OIDC_SSO）
   */
  default String modeCode() {
    return "";
  }

  /**
   * 是否支持当前请求模式（用于未显式传入 loginMode 时的兼容探测）
   */
  boolean supports(AuthCommand command);

  /**
   * 执行凭据核验，失败抛出 BusinessException
   */
  AuthenticatedPrincipal authenticate(AuthCommand command);

  /**
   * 凭据认证命令（同时支持强类型历史字段与可扩展 credentials Map）
   */
  record AuthCommand(
      ChannelType channel,
      AuthModels.LoginMode explicitMode,
      String modeCode,
      String username,
      String password,
      String smsCode,
      String ukeySignature,
      String mobile,
      String qrTicket,
      boolean requireCustomerChannelCheck,
      Map<String, Object> credentials) {

    public AuthCommand(
        ChannelType channel,
        AuthModels.LoginMode explicitMode,
        String username,
        String password,
        String smsCode,
        String ukeySignature,
        String mobile,
        String qrTicket,
        boolean requireCustomerChannelCheck) {
      this(
          channel,
          explicitMode,
          explicitMode != null ? explicitMode.name() : null,
          username,
          password,
          smsCode,
          ukeySignature,
          mobile,
          qrTicket,
          requireCustomerChannelCheck,
          Map.of());
    }

    public String effectiveModeCode() {
      if (modeCode != null && !modeCode.isBlank()) {
        return modeCode.trim().toUpperCase();
      }
      return explicitMode != null ? explicitMode.name() : null;
    }

    /**
     * 优先从扩展凭据 Map 读取参数，兼容回退到历史固定字段
     */
    public String credential(String key, String fallbackValue) {
      if (credentials != null && credentials.get(key) != null) {
        return String.valueOf(credentials.get(key));
      }
      return fallbackValue;
    }
  }

  /**
   * 凭据认证通过后的主体上下文
   */
  record AuthenticatedPrincipal(
      AuthModels.SysUser user,
      AuthModels.LoginMode mode,
      String modeCode,
      String traceDetail) {

    public AuthenticatedPrincipal(
        AuthModels.SysUser user, AuthModels.LoginMode mode, String traceDetail) {
      this(user, mode, mode != null ? mode.name() : "", traceDetail);
    }
  }
}
