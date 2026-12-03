package com.alpha.system.notify.channel;

import com.alpha.system.api.NotificationChannel;
import com.alpha.system.api.SystemDtos;
import com.alpha.system.message.SiteMessageService;
import com.alpha.system.notify.spi.NotificationChannelSender;
import org.springframework.stereotype.Component;

/**
 * 站内信渠道发送器（将站内信抽象为统一通知渠道之一）。
 */
@Component
public class SiteMessageChannelSender implements NotificationChannelSender {

  private final SiteMessageService siteMessageService;

  public SiteMessageChannelSender(SiteMessageService siteMessageService) {
    this.siteMessageService = siteMessageService;
  }

  @Override
  public NotificationChannel channel() {
    return NotificationChannel.SITE_MESSAGE;
  }

  @Override
  public String send(NotificationMessage msg) {
    String msgId = siteMessageService.send(new SystemDtos.SendMessageRequest(
        msg.recipientUserId(), msg.portalChannel(), msg.category(),
        msg.title(), msg.content(), msg.bizRefId()));
    return "siteMessageId=" + msgId;
  }
}
