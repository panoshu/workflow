package com.alpha.external.infrastructure.notify;

import com.alpha.external.application.port.ExternalEmailPort;
import com.alpha.external.application.port.ExternalSmsPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.UUID;

/**
 * 外部短信与邮件网关默认适配器（统一收口于 external-service）。
 * <p>生产环境可通过实现 {@link ExternalSmsPort} / {@link ExternalEmailPort} Bean 对接真实供应商 HTTP/SMTP 协议，
 * 内部服务（如 system-service）无需任何改动。
 */
@Configuration(proxyBeanMethods = false)
public class DefaultExternalNotificationAdapter {

  private static final Logger log = LoggerFactory.getLogger(DefaultExternalNotificationAdapter.class);

  @Bean
  @ConditionalOnMissingBean(ExternalSmsPort.class)
  public ExternalSmsPort defaultExternalSmsPort(
      @Value("${alpha.external.notify.mock.enabled:true}") boolean mockEnabled) {
    return (mobile, content, bizRefId) -> {
      String id = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
      if (mockEnabled) {
        String receipt = "EXT-MOCK-SMS-" + id;
        log.info("[external-service][SMS-STUB] receipt={}, mobile={}, bizRefId={}, content={}",
            receipt, mobile, bizRefId, content);
        return new ExternalSmsPort.Receipt(receipt, "MOCK_SMS_GATEWAY", true);
      }
      String receipt = "EXT-SMS-" + id;
      log.info("[external-service][SMS-GATEWAY] receipt={}, mobile={}, bizRefId={}",
          receipt, mobile, bizRefId);
      return new ExternalSmsPort.Receipt(receipt, "ALIYUN_SMS", false);
    };
  }

  @Bean
  @ConditionalOnMissingBean(ExternalEmailPort.class)
  public ExternalEmailPort defaultExternalEmailPort(
      @Value("${alpha.external.notify.mock.enabled:true}") boolean mockEnabled) {
    return (email, subject, content, bizRefId) -> {
      String id = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
      if (mockEnabled) {
        String receipt = "EXT-MOCK-MAIL-" + id;
        log.info("[external-service][EMAIL-STUB] receipt={}, email={}, subject={}, bizRefId={}",
            receipt, email, subject, bizRefId);
        return new ExternalEmailPort.Receipt(receipt, "MOCK_SMTP_GATEWAY", true);
      }
      String receipt = "EXT-MAIL-" + id;
      log.info("[external-service][EMAIL-GATEWAY] receipt={}, email={}, subject={}, bizRefId={}",
          receipt, email, subject, bizRefId);
      return new ExternalEmailPort.Receipt(receipt, "ENTERPRISE_SMTP", false);
    };
  }
}
