package com.alpha.system.notify.adapter;

import com.alpha.system.notify.config.NotificationGovernanceProperties;
import com.alpha.system.notify.port.ExternalEmailGatewayPort;
import com.alpha.system.notify.port.ExternalSmsGatewayPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.UUID;

/**
 * 外部短信与邮件网关默认适配器（支持挡板模式与日志模拟）：
 * - 当 alpha.notify.mock.enabled=true 时走本地挡板，不触发真实外部接口调用，日志明确输出 [SMS-STUB挡板]/[EMAIL-STUB挡板]；
 * - 生产环境只需新增 @Component 实现 ExternalSmsGatewayPort / ExternalEmailGatewayPort（例如基于 @HttpExchange 调用外部 API），
 * 即可自动替换本默认实现，主流程与业务代码零修改。
 */
@Configuration(proxyBeanMethods = false)
public class LoggingExternalNotificationAdapter {

  private static final Logger log = LoggerFactory.getLogger(LoggingExternalNotificationAdapter.class);

  @Bean
  @ConditionalOnMissingBean(ExternalSmsGatewayPort.class)
  public ExternalSmsGatewayPort defaultSmsGatewayPort(NotificationGovernanceProperties props) {
    return (mobile, content, bizRefId) -> {
      String id = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
      if (props.getMock().isEnabled()) {
        String receipt = "MOCK-SMS-" + id;
        log.info("[SMS-STUB挡板] receipt={}, mobile={}, bizRefId={}, content={}", receipt, mobile, bizRefId, content);
        return receipt;
      }
      String receipt = "SMS-" + id;
      log.info("[外部短信API模拟] receipt={}, mobile={}, bizRefId={}, content={}", receipt, mobile, bizRefId, content);
      return receipt;
    };
  }

  @Bean
  @ConditionalOnMissingBean(ExternalEmailGatewayPort.class)
  public ExternalEmailGatewayPort defaultEmailGatewayPort(NotificationGovernanceProperties props) {
    return (email, subject, content, bizRefId) -> {
      String id = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
      if (props.getMock().isEnabled()) {
        String receipt = "MOCK-MAIL-" + id;
        log.info("[EMAIL-STUB挡板] receipt={}, email={}, subject={}, bizRefId={}", receipt, email, subject, bizRefId);
        return receipt;
      }
      String receipt = "MAIL-" + id;
      log.info("[外部邮件API模拟] receipt={}, email={}, subject={}, bizRefId={}", receipt, email, subject, bizRefId);
      return receipt;
    };
  }
}
