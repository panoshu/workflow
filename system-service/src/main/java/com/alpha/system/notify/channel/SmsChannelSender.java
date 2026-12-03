package com.alpha.system.notify.channel;

import com.alpha.system.api.NotificationChannel;
import com.alpha.system.notify.port.ExternalSmsGatewayPort;
import com.alpha.system.notify.spi.NotificationChannelSender;
import org.springframework.stereotype.Component;

/**
 * 短信渠道发送器（仅依赖 ExternalSmsGatewayPort 抽象端口，与具体外部 API 彻底隔离）。
 */
@Component
public class SmsChannelSender implements NotificationChannelSender {

  private final ExternalSmsGatewayPort smsPort;

  public SmsChannelSender(ExternalSmsGatewayPort smsPort) {
    this.smsPort = smsPort;
  }

  @Override
  public NotificationChannel channel() {
    return NotificationChannel.SMS;
  }

  @Override
  public String send(NotificationMessage msg) {
    String target = (msg.recipientAddress() != null && !msg.recipientAddress().isBlank())
        ? msg.recipientAddress() : msg.recipientUserId();
    return smsPort.sendSms(target, "【" + msg.title() + "】" + msg.content(), msg.bizRefId());
  }
}
