package com.alpha.auth.application.service;

import com.alpha.auth.domain.model.AuthModels;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import org.springframework.stereotype.Component;

/**
 * 客户渠道准入与允许登录方式统一校验器：
 * <p>收口所有登录策略对客户渠道开通状态与 {@code allowedLoginModes} 白名单的校验，
 * 避免各策略重复实现或遗漏检查。
 */
@Component
public class CustomerChannelPolicyValidator {

  private final AuthModels.AuthRepository repo;

  public CustomerChannelPolicyValidator(AuthModels.AuthRepository repo) {
    this.repo = repo;
  }

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override
      public String code() {
        return code;
      }

      @Override
      public String message() {
        return msg;
      }
    };
  }

  public void validateChannelAndMode(
      ChannelType channel, String customerCode, String modeCode, boolean requireCheck) {
    if (!requireCheck || channel != ChannelType.INTERNET || customerCode == null || customerCode.isBlank()) {
      return;
    }
    AuthModels.CustomerChannelConfig cfg = repo.findCustomerConfig(customerCode);
    if (cfg == null || !cfg.internetEnabled()) {
      throw new BusinessException(err("AUTH_CHANNEL_DISABLED", "该客户未开通网上渠道: " + customerCode));
    }
    if (cfg.allowedLoginModes() != null
        && !cfg.allowedLoginModes().isEmpty()
        && !cfg.allowedLoginModes().contains(modeCode)) {
      throw new BusinessException(err("AUTH_MODE_DISABLED", "该客户未开通登录方式: " + modeCode));
    }
  }
}
