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

@Aspect
public class ReplayProtectionAspect {

  private final CacheClient cacheClient;

  public ReplayProtectionAspect(CacheClient cacheClient) {
    this.cacheClient = cacheClient;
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
    long ts = Long.parseLong(tsStr);
    long nowSec = System.currentTimeMillis() / 1000L;
    if (Math.abs(nowSec - ts) > replayProtected.windowSeconds()) {
      throw new BusinessException(err("AUTH_REPLAY_EXPIRED", "请求时间戳超出允许窗口"));
    }
    if (cacheClient != null) {
      if (cacheClient.get("replay-nonce", nonce, String.class).isPresent()) {
        throw new BusinessException(err("AUTH_REPLAY_DUPLICATE", "请勿重复提交交易"));
      }
      cacheClient.put("replay-nonce", nonce, "1");
    }
  }

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override public String code() { return code; }
      @Override public String message() { return msg; }
    };
  }
}
