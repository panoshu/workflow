package com.alpha.core.auth.starter;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpLogic;
import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.AuthSessionContext;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.Optional;

public class SaTokenAuthContextAccessor implements AuthContextAccessor {

  public static final String HEADER_CHANNEL = "X-Channel";

  private final StpChannelManager channelManager;

  public SaTokenAuthContextAccessor(StpChannelManager channelManager) {
    this.channelManager = channelManager;
  }

  @Override
  public Optional<AuthSessionContext> current() {
    ChannelType channel = resolveChannel();
    if (channel == null) {
      return Optional.empty();
    }
    StpLogic logic = channelManager.logic(channel);
    if (!logic.isLogin()) {
      return Optional.empty();
    }
    SaSession tokenSession = logic.getTokenSession();
    AuthSessionContext ctx = (AuthSessionContext) tokenSession.get(StpChannelManager.SESSION_KEY_CONTEXT);
    if (ctx != null && ctx.secondaryExpiresAt() != null && ctx.secondaryExpiresAt().isBefore(Instant.now())) {
      // 网点二次登录超时自动清理
      AuthSessionContext cleared = new AuthSessionContext(
          ctx.channel(), ctx.loginUserId(), null, ctx.tellerId(), null, null, null);
      tokenSession.set(StpChannelManager.SESSION_KEY_CONTEXT, cleared);
      return Optional.of(cleared);
    }
    return Optional.ofNullable(ctx);
  }

  @Override
  public AuthSessionContext requireAuthenticated() {
    return current().orElseThrow(() -> new BusinessException(simpleErr("AUTH_401", "未登录或会话已过期")));
  }

  @Override
  public boolean hasPermission(String permissionCode) {
    ChannelType channel = resolveChannel();
    if (channel == null) return false;
    return channelManager.logic(channel).hasPermission(permissionCode);
  }

  @Override
  public void checkPermission(String permissionCode) {
    ChannelType channel = resolveChannel();
    if (channel == null) {
      throw new BusinessException(simpleErr("AUTH_401", "未识别的渠道会话"));
    }
    channelManager.logic(channel).checkPermission(permissionCode);
  }

  @Override
  public void checkPlanScope(String targetPlanCode) {
    AuthSessionContext ctx = requireAuthenticated();
    if (!ctx.isPlanAllowed(targetPlanCode)) {
      throw new BusinessException(simpleErr("AUTH_403_PLAN", "无权越权操作非当前选定计划: " + targetPlanCode));
    }
  }

  public ChannelType resolveChannel() {
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
      HttpServletRequest req = attrs.getRequest();
      String ch = req.getHeader(HEADER_CHANNEL);
      if (ch != null && !ch.isBlank()) {
        return ChannelType.valueOf(ch.trim().toUpperCase());
      }
      for (ChannelType ct : ChannelType.values()) {
        String tk = req.getHeader(ct.tokenHeader());
        if (tk != null && !tk.isBlank()) {
          return ct;
        }
      }
    }
    return null;
  }

  private static ErrorDefinition simpleErr(String code, String msg) {
    return new ErrorDefinition() {
      @Override public String code() { return code; }
      @Override public String message() { return msg; }
    };
  }
}
