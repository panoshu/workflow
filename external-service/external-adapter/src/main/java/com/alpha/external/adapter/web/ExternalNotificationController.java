package com.alpha.external.adapter.web;

import com.alpha.core.web.api.ApiResult;
import com.alpha.external.api.ExternalNotificationApi;
import com.alpha.external.api.dto.EmailSendDTO;
import com.alpha.external.api.dto.NotificationReceiptDTO;
import com.alpha.external.api.dto.SmsSendDTO;
import com.alpha.external.application.port.ExternalEmailPort;
import com.alpha.external.application.port.ExternalSmsPort;
import com.alpha.external.application.service.ExternalNotificationService;
import org.springframework.web.bind.annotation.RestController;

/**
 * 外部短信与邮件网关统一控制器（暴露稳定的内部 HTTP 接口供 system-service 等内部服务调用）。
 */
@RestController
public class ExternalNotificationController implements ExternalNotificationApi {

  private final ExternalNotificationService notificationService;

  public ExternalNotificationController(ExternalNotificationService notificationService) {
    this.notificationService = notificationService;
  }

  @Override
  public ApiResult<NotificationReceiptDTO> sendSms(SmsSendDTO request) {
    ExternalSmsPort.Receipt receipt =
        notificationService.sendSms(request.mobile(), request.content(), request.bizRefId());
    return ApiResult.success(
        new NotificationReceiptDTO(
            receipt.receiptId(), "SMS", receipt.provider(), receipt.mockMode()));
  }

  @Override
  public ApiResult<NotificationReceiptDTO> sendEmail(EmailSendDTO request) {
    ExternalEmailPort.Receipt receipt =
        notificationService.sendEmail(
            request.email(), request.subject(), request.content(), request.bizRefId());
    return ApiResult.success(
        new NotificationReceiptDTO(
            receipt.receiptId(), "EMAIL", receipt.provider(), receipt.mockMode()));
  }
}
