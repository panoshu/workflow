package com.alpha.auth.application.strategy;

import cn.dev33.satoken.SaManager;
import com.alpha.auth.domain.model.AuthModels;
import com.alpha.auth.domain.model.CredentialAuthenticator;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/**
 * 移动端扫码确认登录策略（支持互联网主登录与网点柜面二次扫码授权）。
 */
@Component
public class QrCodeAuthenticator implements CredentialAuthenticator {

  public static final String QR_CACHE_PREFIX = "auth:qr:ticket:";

  private final AuthModels.AuthRepository repo;
  private final ObjectMapper objectMapper;

  public QrCodeAuthenticator(AuthModels.AuthRepository repo, ObjectMapper objectMapper) {
    this.repo = repo;
    this.objectMapper = objectMapper;
  }

  @Override
  public boolean supports(AuthCommand cmd) {
    if (cmd.explicitMode() != null) {
      return cmd.explicitMode() == AuthModels.LoginMode.QR_CODE;
    }
    return cmd.qrTicket() != null && !cmd.qrTicket().isBlank();
  }

  @Override
  public AuthenticatedPrincipal authenticate(AuthCommand cmd) {
    String key = QR_CACHE_PREFIX + cmd.qrTicket();
    String json = SaManager.getSaTokenDao().get(key);
    AuthModels.QrTicketState state = null;
    if (json != null && !json.isBlank()) {
      try {
        state = objectMapper.readValue(json, AuthModels.QrTicketState.class);
      } catch (Exception ignored) {
      }
    }
    if (state == null || !"CONFIRMED".equals(state.status())) {
      throw new BusinessException(err("AUTH_QR_NOT_CONFIRMED", "二维码未确认或已过期"));
    }
    AuthModels.SysUser user = repo.findUserById(state.confirmedUserId());
    if (user == null || !user.enabled() || user.channel() != cmd.channel()) {
      throw new BusinessException(err("AUTH_QR_USER_INVALID", "扫码确认用户不存在或渠道不匹配"));
    }
    // 消费后立即删除，防止票据重复使用
    SaManager.getSaTokenDao().delete(key);
    return new AuthenticatedPrincipal(user, AuthModels.LoginMode.QR_CODE, "扫码票据核验通过(" + cmd.qrTicket() + ")");
  }

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override public String code() { return code; }
      @Override public String message() { return msg; }
    };
  }
}
