package com.alpha.auth.application.service;

import com.alpha.auth.api.dto.AuthDtos;
import com.alpha.auth.domain.model.AuthModels;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/**
 * 扫码登录票据生命周期独立服务（从 AuthApplicationService 剥离特定登录方式的辅助流程，支持多渠道扫码）。
 */
@Service
public class QrTicketService {

  private static final Logger log = LoggerFactory.getLogger(QrTicketService.class);
  private static final long QR_TTL_SECONDS = 300L;

  private final AuthModels.AuthRepository repo;
  private final AuthModels.QrTicketStorePort qrStore;

  public QrTicketService(
      AuthModels.AuthRepository repo,
      @Autowired(required = false) AuthModels.QrTicketStorePort qrStore) {
    this.repo = repo;
    this.qrStore = qrStore;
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

  public AuthDtos.QrTicketResponse createTicket() {
    String ticket = "QR-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    AuthModels.QrTicketState state =
        new AuthModels.QrTicketState(ticket, "PENDING", null, Instant.now());
    if (qrStore != null) {
      qrStore.save(state, QR_TTL_SECONDS);
    }
    return new AuthDtos.QrTicketResponse(
        ticket, "https://auth.alpha.local/qr/confirm?ticket=" + ticket, "PENDING");
  }

  public AuthDtos.QrTicketResponse confirmTicket(
      AuthDtos.QrConfirmRequest req, ChannelType channel) {
    ChannelType effectiveChannel = channel != null ? channel : ChannelType.INTERNET;
    AuthModels.QrTicketState existing = qrStore != null ? qrStore.find(req.qrTicket()) : null;
    if (existing == null) {
      throw new BusinessException(err("AUTH_QR_EXPIRED", "二维码已过期或不存在"));
    }
    AuthModels.SysUser user =
        repo.findUserByUsernameAndChannel(req.username(), effectiveChannel);
    if (user == null || !user.enabled()) {
      throw new BusinessException(err("AUTH_QR_USER_NOT_FOUND", "扫码确认账号无效或已锁定"));
    }
    AuthModels.QrTicketState confirmed =
        new AuthModels.QrTicketState(req.qrTicket(), "CONFIRMED", user.userId(), Instant.now());
    qrStore.save(confirmed, QR_TTL_SECONDS);
    log.info("扫码登录确认成功: qrTicket={}, channel={}, userId={}",
        req.qrTicket(), effectiveChannel, user.userId());
    return new AuthDtos.QrTicketResponse(req.qrTicket(), null, "CONFIRMED");
  }
}
