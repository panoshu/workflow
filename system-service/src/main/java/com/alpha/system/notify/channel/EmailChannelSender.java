package com.alpha.system.notify.channel;

import com.alpha.system.api.NotificationChannel;
import com.alpha.system.notify.port.ExternalEmailGatewayPort;
import com.alpha.system.notify.spi.NotificationChannelSender;
import org.springframework.stereotype.Component;

/**
 * 邮件渠道发送器（仅依赖 ExternalEmailGatewayPort 抽象端口，与具体外部 API 彻底隔离）。
 */
@Component
public class EmailChannelSender implements NotificationChannelSender {

  private final ExternalEmailGatewayPort emailPort;

  public EmailChannelSender(ExternalEmailGatewayPort emailPort) {
    this.emailPort = emailPort;
  }

  @Override
  public NotificationChannel channel() {
    return NotificationChannel.EMAIL;
  }

  @Override
  public String send(NotificationMessage msg) {
    String target = (msg.recipientAddress() != null && !msg.recipientAddress().isBlank())
        ? msg.recipientAddress() : msg.recipientUserId();
    return emailPort.sendEmail(target, msg.title(), msg.content(), msg.bizRefId());
  }
}
