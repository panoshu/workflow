package com.alpha.system.notify;

import com.alpha.core.exception.BusinessException;
import com.alpha.system.api.NotificationChannel;
import com.alpha.system.api.SystemDtos;
import com.alpha.system.notify.port.NotificationAuditRepository;
import com.alpha.system.notify.spi.NotificationChannelSender;
import com.alpha.system.notify.spi.NotificationEventTranslator;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 统一多渠道通知中心编排器（符合开闭原则与依赖倒置原则）：
 * 主流程只面向 NotificationChannelSender 抽象策略分发，对外部适配器是否启用挡板完全无感知；
 * 发送前执行分级频控守卫（仅 SMS/EMAIL 限流，SITE_MESSAGE 免限流），单渠道异常隔离且全量记录投递流水。
 */
@Service
public class NotificationDispatcher {

  private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

  private final Map<NotificationChannel, NotificationChannelSender> senders = new EnumMap<>(NotificationChannel.class);
  private final List<NotificationEventTranslator> translators;
  private final NotificationAuditRepository auditRepository;
  private final NotificationRateLimiter rateLimiter;

  public NotificationDispatcher(
      List<NotificationChannelSender> senderList,
      List<NotificationEventTranslator> translators,
      NotificationAuditRepository auditRepository,
      NotificationRateLimiter rateLimiter) {
    for (NotificationChannelSender sender : senderList) {
      this.senders.put(sender.channel(), sender);
    }
    this.translators = translators;
    this.auditRepository = auditRepository;
    this.rateLimiter = rateLimiter;
  }

  public List<SystemDtos.ChannelDispatchResult> dispatch(SystemDtos.SendNotificationRequest req) {
    Set<NotificationChannel> targetChannels = (req.channels() == null || req.channels().isEmpty())
        ? Set.of(NotificationChannel.SITE_MESSAGE)
        : req.channels();

    String rateTarget = (req.recipientAddress() != null && !req.recipientAddress().isBlank())
        ? req.recipientAddress()
        : req.recipientUserId();

    List<SystemDtos.ChannelDispatchResult> results = new ArrayList<>(targetChannels.size());
    for (NotificationChannel channel : targetChannels) {
      String notificationId = "NTF-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
      NotificationChannelSender sender = senders.get(channel);
      if (sender == null) {
        auditRepository.saveLog(
            notificationId, channel.name(), req.recipientUserId(), req.recipientAddress(),
            req.title(), "FAILED", "未注册渠道发送器", req.bizRefId());
        results.add(new SystemDtos.ChannelDispatchResult(notificationId, channel, "FAILED", "未注册渠道发送器"));
        continue;
      }

      try {
        rateLimiter.checkAndAcquire(channel, rateTarget);

        NotificationChannelSender.NotificationMessage msg = new NotificationChannelSender.NotificationMessage(
            notificationId,
            req.recipientUserId(),
            req.recipientAddress(),
            req.portalChannel() != null ? req.portalChannel() : "ALL",
            req.category() != null ? req.category() : "SYSTEM",
            req.title(),
            req.content(),
            req.bizRefId());
        String receipt = sender.send(msg);

        auditRepository.saveLog(
            notificationId, channel.name(), req.recipientUserId(), req.recipientAddress(),
            req.title(), "SENT", null, req.bizRefId());
        results.add(new SystemDtos.ChannelDispatchResult(notificationId, channel, "SENT", receipt));
      } catch (BusinessException be) {
        String status = (be.getMessage() != null && be.getMessage().contains("过于频繁")) ? "RATE_LIMITED" : "FAILED";
        log.warn("通知渠道受限/失败: status={}, channel={}, recipient={}, err={}",
            status, channel, req.recipientUserId(), be.getMessage());
        auditRepository.saveLog(
            notificationId, channel.name(), req.recipientUserId(), req.recipientAddress(),
            req.title(), status, be.getMessage(), req.bizRefId());
        results.add(new SystemDtos.ChannelDispatchResult(notificationId, channel, status, be.getMessage()));
      } catch (Exception ex) {
        log.warn("通知渠道投递失败(已隔离不影响其他渠道): channel={}, recipient={}, err={}",
            channel, req.recipientUserId(), ex.getMessage());
        auditRepository.saveLog(
            notificationId, channel.name(), req.recipientUserId(), req.recipientAddress(),
            req.title(), "FAILED", ex.getMessage(), req.bizRefId());
        results.add(new SystemDtos.ChannelDispatchResult(notificationId, channel, "FAILED", ex.getMessage()));
      }
    }
    return results;
  }

  /**
   * 消费领域事件并翻译为多渠道通知
   */
  public void onDomainEvent(String eventType, JsonNode payload) {
    for (NotificationEventTranslator translator : translators) {
      if (translator.supports(eventType)) {
        translator.translate(eventType, payload).ifPresent(this::dispatch);
      }
    }
  }

  public List<SystemDtos.NotificationLogView> recentLogs(int limit) {
    return auditRepository.findRecent(Math.min(Math.max(limit, 1), 200));
  }
}
