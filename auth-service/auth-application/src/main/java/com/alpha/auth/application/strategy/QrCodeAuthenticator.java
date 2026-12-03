package com.alpha.auth.application.strategy;

import cn.dev33.satoken.SaManager;
import com.alpha.auth.application.service.CustomerChannelPolicyValidator;
import com.alpha.auth.domain.model.AuthModels;
import com.alpha.auth.domain.model.CredentialAuthenticator;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 移动端扫码确认登录策略（支持互联网主登录与网点柜面二次扫码授权）。
 */
@Component
public class QrCodeAuthenticator implements CredentialAuthenticator {

  public static final String MODE_CODE = AuthModels.LoginMode.QR_CODE.name();
  public static final String QR_CACHE_PREFIX = "auth:qr:ticket:";

  private final AuthModels.AuthRepository repo;
  private final ObjectMapper objectMapper;
  private final CustomerChannelPolicyValidator channelPolicyValidator;
  private final AuthModels.QrTicketStorePort qrStore;

  @Autowired
  public QrCodeAuthenticator(
      AuthModels.AuthRepository repo,
      ObjectMapper objectMapper,
      CustomerChannelPolicyValidator channelPolicyValidator,
      @Autowired(required = false) AuthModels.QrTicketStorePort qrStore) {
    this.repo = repo;
    this.objectMapper = objectMapper;
    this.channelPolicyValidator = channelPolicyValidator;
    this.qrStore = qrStore;
  }

  public QrCodeAuthenticator(AuthModels.AuthRepository repo, ObjectMapper objectMapper) {
    this(repo, objectMapper, new CustomerChannelPolicyValidator(repo), null);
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

  @Override
  public String modeCode() {
    return MODE_CODE;
  }

  @Override
  public boolean supports(AuthCommand cmd) {
    if (cmd.effectiveModeCode() != null) {
      return MODE_CODE.equals(cmd.effectiveModeCode());
    }
    String qr = cmd.credential("qrTicket", cmd.qrTicket());
    return qr != null && !qr.isBlank();
  }

  @Override
  public AuthenticatedPrincipal authenticate(AuthCommand cmd) {
    String qrTicket = cmd.credential("qrTicket", cmd.qrTicket());
    AuthModels.QrTicketState state = readTicket(qrTicket);
    if (state == null || !"CONFIRMED".equals(state.status())) {
      throw new BusinessException(err("AUTH_QR_NOT_CONFIRMED", "二维码未确认或已过期"));
    }
    AuthModels.SysUser user = repo.findUserById(state.confirmedUserId());
    if (user == null || user.channel() != cmd.channel()) {
      throw new BusinessException(err("AUTH_QR_USER_INVALID", "扫码确认用户不存在或渠道不匹配"));
    }
    if (!user.enabled()) {
      throw new BusinessException(err("AUTH_USER_LOCKED", "账号已被锁定或停用，请联系管理员解锁"));
    }
    channelPolicyValidator.validateChannelAndMode(
        cmd.channel(), user.customerCode(), MODE_CODE, cmd.requireCustomerChannelCheck());

    deleteTicket(qrTicket);
    return new AuthenticatedPrincipal(
        user, AuthModels.LoginMode.QR_CODE, MODE_CODE, "扫码票据核验通过(" + qrTicket + ")");
  }

  private AuthModels.QrTicketState readTicket(String qrTicket) {
    if (qrStore != null) {
      return qrStore.find(qrTicket);
    }
    String json = SaManager.getSaTokenDao().get(QR_CACHE_PREFIX + qrTicket);
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return objectMapper.readValue(json, AuthModels.QrTicketState.class);
    } catch (Exception ignored) {
      return null;
    }
  }

  private void deleteTicket(String qrTicket) {
    if (qrStore != null) {
      qrStore.delete(qrTicket);
    } else {
      SaManager.getSaTokenDao().delete(QR_CACHE_PREFIX + qrTicket);
    }
  }
}
