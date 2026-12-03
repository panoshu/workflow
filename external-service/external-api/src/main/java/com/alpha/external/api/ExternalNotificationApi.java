package com.alpha.external.api;

import com.alpha.core.web.api.ApiResult;
import com.alpha.external.api.dto.EmailSendDTO;
import com.alpha.external.api.dto.NotificationReceiptDTO;
import com.alpha.external.api.dto.SmsSendDTO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/**
 * 外部通知网关统一接口契约（由 external-service 统一对外集成短信/邮件供应商，内部服务通过 @HttpExchange 调用）。
 */
@HttpExchange("/api/v1/external/notifications")
public interface ExternalNotificationApi {

  /**
   * 发送外部短信。
   */
  @PostExchange("/sms")
  ApiResult<NotificationReceiptDTO> sendSms(@RequestBody @Valid SmsSendDTO request);

  /**
   * 发送外部邮件。
   */
  @PostExchange("/email")
  ApiResult<NotificationReceiptDTO> sendEmail(@RequestBody @Valid EmailSendDTO request);
}
