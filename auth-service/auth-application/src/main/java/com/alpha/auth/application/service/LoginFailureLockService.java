package com.alpha.auth.application.service;

import com.alpha.auth.domain.model.AuthModels;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.auth.starter.StpChannelManager;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 登录失败次数锁定服务：
 * <ul>
 *   <li>在窗口期（默认 15 分钟）内连续失败达到阈值（默认 5 次）后：</li>
 *   <li>若用户存在：自动更新数据库中用户状态 {@code enabled = false}（{@link AuthModels.AuthRepository#updateUserEnabled}）、
 *       强制踢出在线会话并记录变更审计流水；</li>
 *   <li>若用户不存在：通过缓存计数在窗口期内拒绝请求，防止用户名枚举与暴力撞库；</li>
 *   <li>登录成功后立即清零失败计数。</li>
 * </ul>
 */
@Service
public class LoginFailureLockService {

  private static final Logger log = LoggerFactory.getLogger(LoginFailureLockService.class);

  private final AuthModels.AuthRepository repo;
  private final StpChannelManager channelManager;
  private final AuthModels.LoginFailureCounterPort counterPort;
  private final int maxFailures;
  private final long windowSeconds;
  private final Map<String, AtomicInteger> localFallbackCounter = new ConcurrentHashMap<>();

  @Autowired
  public LoginFailureLockService(
      AuthModels.AuthRepository repo,
      StpChannelManager channelManager,
      @Autowired(required = false) AuthModels.LoginFailureCounterPort counterPort,
      @Value("${alpha.auth.login-lock.max-failures:5}") int maxFailures,
      @Value("${alpha.auth.login-lock.window-seconds:900}") long windowSeconds) {
    this.repo = repo;
    this.channelManager = channelManager;
    this.counterPort = counterPort;
    this.maxFailures = Math.max(maxFailures, 1);
    this.windowSeconds = Math.max(windowSeconds, 60L);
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

  public void ensureNotLocked(ChannelType channel, String subjectKey, AuthModels.SysUser user) {
    if (user != null && !user.enabled()) {
      throw new BusinessException(err("AUTH_USER_LOCKED", "账号已被锁定或停用，请联系管理员解锁"));
    }
    if (subjectKey == null || subjectKey.isBlank()) {
      return;
    }
    String key = lockKey(channel, subjectKey);
    int failures =
        counterPort != null
            ? counterPort.getFailureCount(key)
            : localFallbackCounter.getOrDefault(key, new AtomicInteger(0)).get();
    if (failures >= maxFailures) {
      throw new BusinessException(
          err("AUTH_LOGIN_LOCKED", "连续登录失败次数达到上限(" + maxFailures + "次)，账号已锁定"));
    }
  }

  /**
   * 记录一次登录失败；若达到锁定阈值则持久化锁定数据库用户并踢出在线会话。
   *
   * @return 本次失败后是否触发锁定
   */
  public boolean recordFailure(ChannelType channel, String subjectKey, AuthModels.SysUser user) {
    if (subjectKey == null || subjectKey.isBlank()) {
      return false;
    }
    String key = lockKey(channel, subjectKey);
    int count =
        counterPort != null
            ? counterPort.incrementFailure(key, windowSeconds)
            : localFallbackCounter.computeIfAbsent(key, k -> new AtomicInteger(0)).incrementAndGet();

    if (count >= maxFailures && user != null && user.enabled()) {
      repo.updateUserEnabled(user.userId(), false);
      if (channelManager != null) {
        try {
          channelManager.logic(user.channel()).kickout(user.userId());
        } catch (Exception ignored) {
        }
      }
      repo.saveChangeAudit(
          new AuthModels.ChangeAuditRecord(
              "AUD-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10),
              "USER",
              user.userId(),
              "LOCK_MAX_FAILURES",
              "SYSTEM",
              "{\"enabled\":true}",
              "{\"enabled\":false,\"failCount\":" + count + "}",
              "连续登录失败超限(" + count + "/" + maxFailures + ")自动锁定用户",
              Instant.now()));
      log.warn("用户连续登录失败超限，已锁定数据库状态: userId={}, channel={}, failCount={}",
          user.userId(), channel, count);
      return true;
    }
    return count >= maxFailures;
  }

  public void resetOnSuccess(ChannelType channel, String subjectKey) {
    if (subjectKey == null || subjectKey.isBlank()) {
      return;
    }
    String key = lockKey(channel, subjectKey);
    if (counterPort != null) {
      counterPort.resetFailure(key);
    } else {
      localFallbackCounter.remove(key);
    }
  }

  private String lockKey(ChannelType channel, String subjectKey) {
    return (channel != null ? channel.name() : "UNKNOWN") + ":" + subjectKey.trim();
  }
}
