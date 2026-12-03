package com.alpha.system.api;

import com.alpha.core.web.api.ApiResult;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.util.List;

/**
 * 统一多渠道通知中心 @HttpExchange 声明式客户端接口（支持站内信、短信、邮件）。
 */
@HttpExchange("/api/v1/system/notifications")
public interface NotificationClient {

  @PostExchange("/send")
  ApiResult<List<SystemDtos.ChannelDispatchResult>> send(@RequestBody SystemDtos.SendNotificationRequest request);
}
