package com.alpha.system.notify;

import com.alpha.core.exception.BusinessException;
import com.alpha.system.api.NotificationChannel;
import com.alpha.system.notify.config.NotificationGovernanceProperties;
import com.alpha.system.notify.port.NotifyStateStorePort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("多渠道通知频率限制守卫纯单元测试")
class NotificationRateLimiterTest {

  @Mock
  NotifyStateStorePort stateStore;

  @Test
  void shouldExemptSiteMessageAndEnforceSmsEmailLimits() {
    NotificationGovernanceProperties props = new NotificationGovernanceProperties();
    props.getRateLimit().setEnabled(true);
    props.getRateLimit().setPerMinute(1);
    props.getRateLimit().setPerHour(5);
    props.getRateLimit().setPerDay(10);

    NotificationRateLimiter limiter = new NotificationRateLimiter(props, stateStore);

    // 1. 站内信免限流，不消耗 Redis 配额
    assertThatCode(() -> {
      limiter.checkAndAcquire(NotificationChannel.SITE_MESSAGE, "u-op-1");
      limiter.checkAndAcquire(NotificationChannel.SITE_MESSAGE, "u-op-1");
    }).doesNotThrowAnyException();
    verifyNoInteractions(stateStore);

    // 2. 短信首次发送放行（1m=1, 1h=1, 1d=1），第二次超出每分钟上限被拦截
    when(stateStore.incrementWithTtl(contains(":1m:"), any())).thenReturn(1L, 2L);
    when(stateStore.incrementWithTtl(contains(":1h:"), any())).thenReturn(1L);
    when(stateStore.incrementWithTtl(contains(":1d:"), any())).thenReturn(1L);

    assertThatCode(() -> limiter.checkAndAcquire(NotificationChannel.SMS, "13800138000"))
        .doesNotThrowAnyException();
    assertThatThrownBy(() -> limiter.checkAndAcquire(NotificationChannel.SMS, "13800138000"))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("每分钟上限");
  }
}
