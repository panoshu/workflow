package com.alpha.core.auth.starter;

import com.alpha.core.auth.api.ReplayProtected;
import com.alpha.core.cache.api.CacheClient;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;

@Aspect
public class ReplayProtectionAspect {

  private final CacheClient cacheClient;

  public ReplayProtectionAspect(CacheClient cacheClient) {
    this.cacheClient = cacheClient;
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

  @Before("@annotation(replayProtected)")
  public void verifyNonce(ReplayProtected replayProtected) {
    if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) {
      return;
    }
    HttpServletRequest req = attrs.getRequest();
    String nonce = req.getHeader("X-Nonce");
    String tsStr = req.getHeader("X-Timestamp");
    if (nonce == null || nonce.isBlank() || tsStr == null || tsStr.isBlank()) {
      throw new BusinessException(err("AUTH_REPLAY_MISSING", "缺少防重放请求头 X-Nonce / X-Timestamp"));
    }
    final long ts;
    try {
      ts = Long.parseLong(tsStr.trim());
    } catch (NumberFormatException ex) {
      throw new BusinessException(err("AUTH_REPLAY_INVALID_TS", "非法防重放时间戳 X-Timestamp"));
    }
    long nowSec = System.currentTimeMillis() / 1000L;
    if (Math.abs(nowSec - ts) > replayProtected.windowSeconds()) {
      throw new BusinessException(err("AUTH_REPLAY_EXPIRED", "请求时间戳超出允许窗口"));
    }
    if (cacheClient == null) {
      throw new BusinessException(err("AUTH_REPLAY_STORE_UNAVAILABLE", "防重放缓存服务未就绪"));
    }
    String cleanNonce = nonce.trim();
    Duration ttl = Duration.ofSeconds(Math.max(60L, replayProtected.windowSeconds() * 2L));
    boolean locked = cacheClient.tryLockAndRun("replay-nonce", "lock:" + cleanNonce, Duration.ofSeconds(5), () -> {
      if (cacheClient.get("replay-nonce", cleanNonce, String.class).isPresent()) {
        throw new BusinessException(err("AUTH_REPLAY_DUPLICATE", "请勿重复提交交易"));
      }
      cacheClient.put("replay-nonce", cleanNonce, "1", ttl);
    });
    if (!locked) {
      throw new BusinessException(err("AUTH_REPLAY_DUPLICATE", "交易正在处理中，请勿重复提交"));
    }
  }
}
