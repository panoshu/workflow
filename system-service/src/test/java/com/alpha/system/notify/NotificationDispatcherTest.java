package com.alpha.system.notify;

import com.alpha.system.api.NotificationChannel;
import com.alpha.system.api.SystemDtos;
import com.alpha.system.message.SiteMessageService;
import com.alpha.system.notify.channel.EmailChannelSender;
import com.alpha.system.notify.channel.SiteMessageChannelSender;
import com.alpha.system.notify.channel.SmsChannelSender;
import com.alpha.system.notify.config.NotificationGovernanceProperties;
import com.alpha.system.notify.port.ExternalEmailGatewayPort;
import com.alpha.system.notify.port.ExternalSmsGatewayPort;
import com.alpha.system.notify.port.NotificationAuditRepository;
import com.alpha.system.notify.port.NotifyStateStorePort;
import com.alpha.system.notify.translator.AnnuityProcessNotificationTranslator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("统一多渠道通知中心（站内信/短信/邮件隔离与容错）纯单元测试")
class NotificationDispatcherTest {

  @Mock
  SiteMessageService siteMessageService;
  @Mock
  ExternalSmsGatewayPort smsPort;
  @Mock
  ExternalEmailGatewayPort emailPort;
  @Mock
  NotificationAuditRepository auditRepository;
  @Mock
  NotifyStateStorePort stateStore;

  @Test
  void shouldIsolateChannelFailuresAndTranslateDomainEvents() throws Exception {
    when(siteMessageService.send(any())).thenReturn("MSG-1");
    when(smsPort.sendSms(any(), any(), any())).thenThrow(new RuntimeException("外部短信网关超时"));
    when(emailPort.sendEmail(any(), any(), any(), any())).thenReturn("MAIL-OK-1");
    when(stateStore.incrementWithTtl(any(), any())).thenReturn(1L);

    NotificationGovernanceProperties props = new NotificationGovernanceProperties();
    NotificationRateLimiter rateLimiter = new NotificationRateLimiter(props, stateStore);

    NotificationDispatcher dispatcher = new NotificationDispatcher(
        List.of(
            new SiteMessageChannelSender(siteMessageService),
            new SmsChannelSender(smsPort),
            new EmailChannelSender(emailPort)),
        List.of(new AnnuityProcessNotificationTranslator()),
        auditRepository,
        rateLimiter);

    List<SystemDtos.ChannelDispatchResult> res = dispatcher.dispatch(
        new SystemDtos.SendNotificationRequest(
            "u-op-1", "13800138000", "INTERNET",
            Set.of(NotificationChannel.SITE_MESSAGE, NotificationChannel.SMS, NotificationChannel.EMAIL),
            "WORKFLOW", "受理完成", "您的业务已受理", "A-1"));

    assertThat(res).hasSize(3);
    assertThat(res).anyMatch(r -> r.channel() == NotificationChannel.SITE_MESSAGE && "SENT".equals(r.status()));
    assertThat(res).anyMatch(r -> r.channel() == NotificationChannel.SMS && "FAILED".equals(r.status()));
    assertThat(res).anyMatch(r -> r.channel() == NotificationChannel.EMAIL && "SENT".equals(r.status()));
    verify(auditRepository, times(3)).saveLog(any(), any(), eq("u-op-1"), any(), any(), any(), any(), eq("A-1"));

    // 验证领域事件自动翻译并触发站内信+短信双渠道
    var payload = new ObjectMapper().readTree("{\"operatorId\":\"u-op-1\",\"mobile\":\"13800138000\",\"applyId\":\"A-2\",\"planCode\":\"PLAN-ST-1\"}");
    dispatcher.onDomainEvent("com.alpha.kernel.ApplyAcceptedEvent", payload);
    verify(siteMessageService, times(2)).send(any());
    verify(smsPort, times(2)).sendSms(eq("13800138000"), any(), any());
  }
}
