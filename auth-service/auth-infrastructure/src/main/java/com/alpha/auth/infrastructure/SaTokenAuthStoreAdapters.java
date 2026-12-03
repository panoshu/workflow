package com.alpha.auth.infrastructure;

import cn.dev33.satoken.SaManager;
import com.alpha.auth.application.strategy.QrCodeAuthenticator;
import com.alpha.auth.domain.model.AuthModels;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/**
 * 基于 SaTokenDao（Redis）的扫码票据与登录失败计数存储适配器（隔离应用层对 SaManager 静态 API 的直接耦合）。
 */
@Component
public class SaTokenAuthStoreAdapters
    implements AuthModels.QrTicketStorePort, AuthModels.LoginFailureCounterPort {

  private static final String FAIL_COUNT_PREFIX = "auth:login:fail:";

  private final ObjectMapper objectMapper;

  public SaTokenAuthStoreAdapters(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  public void save(AuthModels.QrTicketState state, long ttlSeconds) {
    try {
      SaManager.getSaTokenDao()
          .set(
              QrCodeAuthenticator.QR_CACHE_PREFIX + state.qrTicket(),
              objectMapper.writeValueAsString(state),
              ttlSeconds);
    } catch (Exception e) {
      throw new IllegalStateException("序列化扫码票据失败", e);
    }
  }

  @Override
  public AuthModels.QrTicketState find(String qrTicket) {
    if (qrTicket == null || qrTicket.isBlank()) {
      return null;
    }
    String json = SaManager.getSaTokenDao().get(QrCodeAuthenticator.QR_CACHE_PREFIX + qrTicket);
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return objectMapper.readValue(json, AuthModels.QrTicketState.class);
    } catch (Exception e) {
      return null;
    }
  }

  @Override
  public void delete(String qrTicket) {
    if (qrTicket != null && !qrTicket.isBlank()) {
      SaManager.getSaTokenDao().delete(QrCodeAuthenticator.QR_CACHE_PREFIX + qrTicket);
    }
  }

  @Override
  public int incrementFailure(String lockKey, long windowSeconds) {
    String key = FAIL_COUNT_PREFIX + lockKey;
    String cur = SaManager.getSaTokenDao().get(key);
    int next = 1;
    if (cur != null && !cur.isBlank()) {
      try {
        next = Integer.parseInt(cur) + 1;
      } catch (NumberFormatException ignored) {
      }
    }
    SaManager.getSaTokenDao().set(key, String.valueOf(next), windowSeconds);
    return next;
  }

  @Override
  public int getFailureCount(String lockKey) {
    String cur = SaManager.getSaTokenDao().get(FAIL_COUNT_PREFIX + lockKey);
    if (cur == null || cur.isBlank()) {
      return 0;
    }
    try {
      return Integer.parseInt(cur);
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  @Override
  public void resetFailure(String lockKey) {
    SaManager.getSaTokenDao().delete(FAIL_COUNT_PREFIX + lockKey);
  }
}
