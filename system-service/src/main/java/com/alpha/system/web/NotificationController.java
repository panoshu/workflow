package com.alpha.system.web;

import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.AuthSessionContext;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.auth.api.CheckPermission;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.web.api.ApiResult;
import com.alpha.core.web.api.WebError;
import com.alpha.system.api.NotificationClient;
import com.alpha.system.api.SystemDtos;
import com.alpha.system.notify.NotificationDispatcher;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 统一多渠道通知中心控制器（仅限总部运营渠道或内部服务调用，防止外网滥发短信/邮件）。
 */
@RestController
@RequestMapping("/api/v1/system/notifications")
public class NotificationController implements NotificationClient {

  private final NotificationDispatcher dispatcher;
  private final AuthContextAccessor authContext;

  public NotificationController(NotificationDispatcher dispatcher, AuthContextAccessor authContext) {
    this.dispatcher = dispatcher;
    this.authContext = authContext;
  }

  @Override
  @CheckPermission("SYS:NOTIFY:SEND")
  public ApiResult<List<SystemDtos.ChannelDispatchResult>> send(SystemDtos.SendNotificationRequest request) {
    requireHqAdmin();
    return ApiResult.success(dispatcher.dispatch(request));
  }

  @GetMapping("/logs")
  @CheckPermission("SYS:AUDIT:VIEW")
  public ApiResult<List<SystemDtos.NotificationLogView>> logs(
      @RequestParam(value = "limit", defaultValue = "50") int limit) {
    requireHqAdmin();
    return ApiResult.success(dispatcher.recentLogs(limit));
  }

  private void requireHqAdmin() {
    AuthSessionContext ctx = authContext.requireAuthenticated();
    if (ctx.channel() != ChannelType.HQ) {
      throw new BusinessException(WebError.FORBIDDEN).withContext("reason", "仅总部运营(HQ)渠道允许调用通知调度接口");
    }
  }
}
