package com.alpha.system.notify.verify;

import com.alpha.core.exception.BusinessException;
import com.alpha.system.api.NotificationChannel;
import com.alpha.system.api.SystemDtos;
import com.alpha.system.notify.NotificationDispatcher;
import com.alpha.system.notify.NotificationRateLimiter;
import com.alpha.system.notify.channel.EmailChannelSender;
import com.alpha.system.notify.channel.SmsChannelSender;
import com.alpha.system.notify.config.NotificationGovernanceProperties;
import com.alpha.system.notify.port.NotificationAuditRepository;
import com.alpha.system.notify.port.NotifyStateStorePort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MockitoExtension.class)
@DisplayName("统一场景化验证码中心纯单元测试")
class VerificationCodeServiceTest {

  @Mock
  NotificationAuditRepository auditRepository;

  @Test
  void shouldSupportMockFixedCodeCooldownAndAttemptLockout() {
    NotificationGovernanceProperties props = new NotificationGovernanceProperties();
    props.getMock().setEnabled(true);
    props.getMock().setFixedCode("123456");

    var loginRule = new NotificationGovernanceProperties.VerifySceneRule();
    loginRule.setCooldownSeconds(60);
    loginRule.setMaxVerifyAttempts(3);
    props.getVerifyScenes().put("LOGIN", loginRule);

    var highRiskRule = new NotificationGovernanceProperties.VerifySceneRule();
    highRiskRule.setCodeType("ALPHANUMERIC");
    highRiskRule.setLength(8);
    highRiskRule.setCooldownSeconds(90);
    highRiskRule.setMockEnabled(false);
    props.getVerifyScenes().put("HIGH_RISK_BIZ", highRiskRule);

    InMemoryStateStore stateStore = new InMemoryStateStore();
    AtomicReference<String> lastSms = new AtomicReference<>();

    NotificationRateLimiter limiter = new NotificationRateLimiter(props, stateStore);
    NotificationDispatcher dispatcher = new NotificationDispatcher(
        List.of(
            new SmsChannelSender((mobile, content, bizRefId) -> {
              lastSms.set(content);
              return "SMS-1";
            }),
            new EmailChannelSender((email, subject, content, bizRefId) -> "MAIL-1")),
        List.of(),
        auditRepository,
        limiter);

    VerificationCodeService service = new VerificationCodeService(props, stateStore, dispatcher);

    // 1. 禁止通过站内信发送验证码
    assertThatThrownBy(() -> service.sendCode(
        new SystemDtos.SendVerifyCodeRequest("LOGIN", NotificationChannel.SITE_MESSAGE, "op1", "1.1.1.1", "u1")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("带外发送");

    // 2. 登录场景正常生成并写入状态存储（挡板模式生成 123456，但响应体对外部完全透明）
    SystemDtos.SendVerifyCodeResponse sent = service.sendCode(
        new SystemDtos.SendVerifyCodeRequest("LOGIN", NotificationChannel.SMS, "13800138000", "10.0.0.1", "op1"));
    assertThat(sent.ttlSeconds()).isEqualTo(300L);
    assertThat(sent.cooldownSeconds()).isEqualTo(60L);
    assertThat(stateStore.get("verify:code:LOGIN:13800138000")).contains("123456");
    assertThat(lastSms.get()).contains("123456");

    // 3. 冷却期内重复发送（同目标 / 同IP）应被拦截
    assertThatThrownBy(() -> service.sendCode(
        new SystemDtos.SendVerifyCodeRequest("LOGIN", NotificationChannel.SMS, "13800138000", "10.0.0.2", "op2")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("操作过于频繁");
    assertThatThrownBy(() -> service.sendCode(
        new SystemDtos.SendVerifyCodeRequest("LOGIN", NotificationChannel.SMS, "13900139000", "10.0.0.1", "op2")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("IP");

    // 4. 校验错误 3 次后立即作废防爆破
    assertThat(service.verifyCode(new SystemDtos.VerifyCodeCheckRequest("LOGIN", "13800138000", "000000", true)).passed()).isFalse();
    assertThat(service.verifyCode(new SystemDtos.VerifyCodeCheckRequest("LOGIN", "13800138000", "000000", true)).passed()).isFalse();
    var third = service.verifyCode(new SystemDtos.VerifyCodeCheckRequest("LOGIN", "13800138000", "000000", true));
    assertThat(third.passed()).isFalse();
    assertThat(third.reason()).contains("已失效");
    // 即便此时再传 123456 也已作废
    assertThat(service.verifyCode(new SystemDtos.VerifyCodeCheckRequest("LOGIN", "13800138000", "123456", true)).passed()).isFalse();

    // 5. 高风险场景关闭挡板并配置 8 位字母数字验证码
    SystemDtos.SendVerifyCodeResponse hr = service.sendCode(
        new SystemDtos.SendVerifyCodeRequest("HIGH_RISK_BIZ", NotificationChannel.EMAIL, "vip@alpha.com", "10.0.0.9", "op1"));
    assertThat(hr.cooldownSeconds()).isEqualTo(90L);
    String generated = stateStore.get("verify:code:HIGH_RISK_BIZ:vip@alpha.com").orElseThrow();
    assertThat(generated).hasSize(8).matches("[2-9A-HJ-NP-Z]{8}");
    assertThat(service.verifyCode(new SystemDtos.VerifyCodeCheckRequest("HIGH_RISK_BIZ", "vip@alpha.com", generated, true)).passed()).isTrue();
  }

  static class InMemoryStateStore implements NotifyStateStorePort {
    private final Map<String, String> store = new ConcurrentHashMap<>();

    @Override
    public void set(String key, String value, Duration ttl) {
      store.put(key, value);
    }

    @Override
    public Optional<String> get(String key) {
      return Optional.ofNullable(store.get(key));
    }

    @Override
    public void delete(String key) {
      store.remove(key);
    }

    @Override
    public boolean setIfAbsent(String key, String value, Duration ttl) {
      return store.putIfAbsent(key, value) == null;
    }

    @Override
    public long incrementWithTtl(String key, Duration ttl) {
      return Long.parseLong(store.merge(key, "1",
          (oldV, one) -> String.valueOf(Long.parseLong(oldV) + 1)));
    }
  }
}
