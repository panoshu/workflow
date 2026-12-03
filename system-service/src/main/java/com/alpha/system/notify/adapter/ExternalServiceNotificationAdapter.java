package com.alpha.system.notify.adapter;

import com.alpha.core.web.api.ApiResult;
import com.alpha.external.api.ExternalNotificationApi;
import com.alpha.external.api.dto.EmailSendDTO;
import com.alpha.external.api.dto.NotificationReceiptDTO;
import com.alpha.external.api.dto.SmsSendDTO;
import com.alpha.system.notify.port.ExternalEmailGatewayPort;
import com.alpha.system.notify.port.ExternalSmsGatewayPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 外部短信与邮件网关统一适配器：
 * <p>严格遵循“所有外部接口调用收口于 external-service”的架构规范，
 * 通过 {@link ExternalNotificationApi}（@HttpExchange）调用 external-service 暴露的稳定接口。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBean(ExternalNotificationApi.class)
public class ExternalServiceNotificationAdapter {

  @Bean
  public ExternalSmsGatewayPort externalServiceSmsGatewayPort(ExternalNotificationApi api) {
    return (mobile, content, bizRefId) -> {
      ApiResult<NotificationReceiptDTO> res = api.sendSms(new SmsSendDTO(mobile, content, bizRefId));
      if (res == null || !res.isSuccess() || res.data() == null) {
        throw new IllegalStateException(
            "调用 external-service 发送短信失败: " + (res == null ? "null" : res.message()));
      }
      return res.data().receiptId();
    };
  }

  @Bean
  public ExternalEmailGatewayPort externalServiceEmailGatewayPort(ExternalNotificationApi api) {
    return (email, subject, content, bizRefId) -> {
      ApiResult<NotificationReceiptDTO> res =
          api.sendEmail(new EmailSendDTO(email, subject, content, bizRefId));
      if (res == null || !res.isSuccess() || res.data() == null) {
        throw new IllegalStateException(
            "调用 external-service 发送邮件失败: " + (res == null ? "null" : res.message()));
      }
      return res.data().receiptId();
    };
  }
}
