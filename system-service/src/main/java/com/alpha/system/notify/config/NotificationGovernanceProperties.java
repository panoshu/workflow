package com.alpha.system.notify.config;

import com.alpha.system.api.NotificationChannel;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 通知中心治理配置（外部挡板开关、SMS/EMAIL 频率限制、分场景验证码规则）。
 */
@ConfigurationProperties(prefix = "alpha.notify")
public class NotificationGovernanceProperties {

  private MockConfig mock = new MockConfig();
  private RateLimitConfig rateLimit = new RateLimitConfig();
  private Map<String, VerifySceneRule> verifyScenes = new HashMap<>();

  public MockConfig getMock() {
    return mock;
  }

  public void setMock(MockConfig mock) {
    this.mock = mock;
  }

  public RateLimitConfig getRateLimit() {
    return rateLimit;
  }

  public void setRateLimit(RateLimitConfig rateLimit) {
    this.rateLimit = rateLimit;
  }

  public Map<String, VerifySceneRule> getVerifyScenes() {
    return verifyScenes;
  }

  public void setVerifyScenes(Map<String, VerifySceneRule> verifyScenes) {
    this.verifyScenes = verifyScenes;
  }

  public VerifySceneRule resolveSceneRule(String scene) {
    if (scene != null && verifyScenes.containsKey(scene)) {
      return verifyScenes.get(scene);
    }
    return verifyScenes.getOrDefault("DEFAULT", new VerifySceneRule());
  }

  public static class MockConfig {
    private boolean enabled = true;
    private String fixedCode = "123456";

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    public String getFixedCode() {
      return fixedCode;
    }

    public void setFixedCode(String fixedCode) {
      this.fixedCode = fixedCode;
    }
  }

  public static class RateLimitConfig {
    private boolean enabled = true;
    /**
     * 默认仅对外部有成本/防轰炸渠道 SMS/EMAIL 限流，SITE_MESSAGE 免限流
     */
    private Set<NotificationChannel> limitedChannels = EnumSet.of(NotificationChannel.SMS, NotificationChannel.EMAIL);
    private int perMinute = 1;
    private int perHour = 10;
    private int perDay = 30;

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    public Set<NotificationChannel> getLimitedChannels() {
      return limitedChannels;
    }

    public void setLimitedChannels(Set<NotificationChannel> limitedChannels) {
      this.limitedChannels = limitedChannels;
    }

    public int getPerMinute() {
      return perMinute;
    }

    public void setPerMinute(int perMinute) {
      this.perMinute = perMinute;
    }

    public int getPerHour() {
      return perHour;
    }

    public void setPerHour(int perHour) {
      this.perHour = perHour;
    }

    public int getPerDay() {
      return perDay;
    }

    public void setPerDay(int perDay) {
      this.perDay = perDay;
    }
  }

  public static class VerifySceneRule {
    /**
     * NUMERIC | ALPHANUMERIC
     */
    private String codeType = "NUMERIC";
    private int length = 6;
    private long ttlSeconds = 300;
    private long cooldownSeconds = 60;
    private int maxVerifyAttempts = 5;
    private Boolean mockEnabled;
    private String mockFixedCode;

    public String getCodeType() {
      return codeType;
    }

    public void setCodeType(String codeType) {
      this.codeType = codeType;
    }

    public int getLength() {
      return length;
    }

    public void setLength(int length) {
      this.length = length;
    }

    public long getTtlSeconds() {
      return ttlSeconds;
    }

    public void setTtlSeconds(long ttlSeconds) {
      this.ttlSeconds = ttlSeconds;
    }

    public long getCooldownSeconds() {
      return cooldownSeconds;
    }

    public void setCooldownSeconds(long cooldownSeconds) {
      this.cooldownSeconds = cooldownSeconds;
    }

    public int getMaxVerifyAttempts() {
      return maxVerifyAttempts;
    }

    public void setMaxVerifyAttempts(int maxVerifyAttempts) {
      this.maxVerifyAttempts = maxVerifyAttempts;
    }

    public Boolean getMockEnabled() {
      return mockEnabled;
    }

    public void setMockEnabled(Boolean mockEnabled) {
      this.mockEnabled = mockEnabled;
    }

    public String getMockFixedCode() {
      return mockFixedCode;
    }

    public void setMockFixedCode(String mockFixedCode) {
      this.mockFixedCode = mockFixedCode;
    }
  }
}
