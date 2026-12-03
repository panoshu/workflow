package com.alpha.system.notify;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import com.alpha.system.api.NotificationChannel;
import com.alpha.system.notify.config.NotificationGovernanceProperties;
import com.alpha.system.notify.port.NotifyStateStorePort;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 短信/邮件发送频率限制守卫（按分钟/小时/天三级配额控制；站内信 SITE_MESSAGE 默认免限流）。
 */
@Component
public class NotificationRateLimiter {

  private final NotificationGovernanceProperties props;
  private final NotifyStateStorePort stateStore;

  public NotificationRateLimiter(
      NotificationGovernanceProperties props,
      NotifyStateStorePort stateStore) {
    this.props = props;
    this.stateStore = stateStore;
  }

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override
      public String code() {
        return code;
      }

      @Override
      public String message() {
        return msg;
      }
    };
  }

  public void checkAndAcquire(NotificationChannel channel, String target) {
    NotificationGovernanceProperties.RateLimitConfig cfg = props.getRateLimit();
    if (!cfg.isEnabled() || target == null || target.isBlank()) {
      return;
    }
    if (cfg.getLimitedChannels() == null || !cfg.getLimitedChannels().contains(channel)) {
      // 站内信等内部渠道默认免限流
      return;
    }

    String safeTarget = target.trim();
    checkWindow("notify:limit:" + channel.name() + ":1m:" + safeTarget, Duration.ofMinutes(1), cfg.getPerMinute(), "每分钟");
    checkWindow("notify:limit:" + channel.name() + ":1h:" + safeTarget, Duration.ofHours(1), cfg.getPerHour(), "每小时");
    checkWindow("notify:limit:" + channel.name() + ":1d:" + safeTarget, Duration.ofDays(1), cfg.getPerDay(), "每天");
  }

  private void checkWindow(String key, Duration window, int limit, String label) {
    if (limit <= 0) {
      return;
    }
    long count = stateStore.incrementWithTtl(key, window);
    if (count > limit) {
      throw new BusinessException(err(
          "NOTIFY_RATE_LIMIT",
          "通知发送过于频繁（超出" + label + "上限 " + limit + " 次），请稍后再试"));
    }
  }
}
