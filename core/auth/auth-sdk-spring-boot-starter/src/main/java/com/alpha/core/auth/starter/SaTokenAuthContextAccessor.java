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
import java.util.Collection;
import java.util.Optional;

public class SaTokenAuthContextAccessor implements AuthContextAccessor {

  public static final String HEADER_CHANNEL = "X-Channel";

  private final StpChannelManager channelManager;

  public SaTokenAuthContextAccessor(StpChannelManager channelManager) {
    this.channelManager = channelManager;
  }

  /**
   * 支持精确匹配与 BIZ:* / * 通配符匹配
   */
  static boolean matchesAnyPermission(Collection<?> grantedPerms, String required) {
    for (Object item : grantedPerms) {
      if (item == null) continue;
      String g = String.valueOf(item);
      if ("*".equals(g) || "*:*".equals(g) || g.equals(required)) {
        return true;
      }
      if (g.endsWith(":*")) {
        String prefix = g.substring(0, g.length() - 1);
        if (required.startsWith(prefix)) {
          return true;
        }
      }
    }
    return false;
  }

  private static ErrorDefinition simpleErr(String code, String msg) {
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
      AuthSessionContext cleared = new AuthSessionContext(
          ctx.channel(), ctx.loginUserId(), null, ctx.tellerId(), null, null, null);
      tokenSession.set(StpChannelManager.SESSION_KEY_CONTEXT, cleared);
      return Optional.of(cleared);
    }
    return Optional.ofNullable(ctx);
  }

  @Override
  public AuthSessionContext requireAuthenticated() {
    return current().orElseThrow(() -> new BusinessException(simpleErr("WEB.0002", "未登录或会话已过期")));
  }

  @Override
  public boolean hasPermission(String permissionCode) {
    if (permissionCode == null || permissionCode.isBlank()) {
      return true;
    }
    ChannelType channel = resolveChannel();
    if (channel == null) {
      return false;
    }
    StpLogic logic = channelManager.logic(channel);
    if (!logic.isLogin()) {
      return false;
    }
    Object raw = logic.getTokenSession().get(StpChannelManager.SESSION_KEY_PERMISSIONS);
    if (raw instanceof Collection<?> perms) {
      return matchesAnyPermission(perms, permissionCode);
    }
    return logic.hasPermission(permissionCode);
  }

  @Override
  public void checkPermission(String permissionCode) {
    ChannelType channel = resolveChannel();
    if (channel == null || !channelManager.logic(channel).isLogin()) {
      throw new BusinessException(simpleErr("WEB.0002", "未识别或已过期的渠道会话"));
    }
    if (!hasPermission(permissionCode)) {
      throw new BusinessException(simpleErr("WEB.0003", "缺少操作权限: " + permissionCode));
    }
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
}
