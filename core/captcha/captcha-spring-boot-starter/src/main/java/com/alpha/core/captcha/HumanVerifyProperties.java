package com.alpha.core.captcha;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 人机校验全局与场景级配置属性（{@code alpha.captcha.*}）。
 */
@ConfigurationProperties(prefix = "alpha.captcha")
public class HumanVerifyProperties {

  /**
   * 全局总开关
   */
  private boolean enabled = true;

  /**
   * 挑战有效期（秒）
   */
  private long challengeTtlSeconds = 120;

  /**
   * 验证通过后签发的一次性通行令牌有效期（秒）
   */
  private long passTokenTtlSeconds = 180;

  /**
   * 风险计数窗口（秒）
   */
  private long riskWindowSeconds = 300;

  /**
   * 按业务场景独立配置（如 SMS_SEND、FILE_DOWNLOAD、FILE_UPLOAD）
   */
  private Map<String, SceneRule> scenes = new LinkedHashMap<>();

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public long getChallengeTtlSeconds() {
    return challengeTtlSeconds;
  }

  public void setChallengeTtlSeconds(long challengeTtlSeconds) {
    this.challengeTtlSeconds = challengeTtlSeconds;
  }

  public long getPassTokenTtlSeconds() {
    return passTokenTtlSeconds;
  }

  public void setPassTokenTtlSeconds(long passTokenTtlSeconds) {
    this.passTokenTtlSeconds = passTokenTtlSeconds;
  }

  public long getRiskWindowSeconds() {
    return riskWindowSeconds;
  }

  public void setRiskWindowSeconds(long riskWindowSeconds) {
    this.riskWindowSeconds = riskWindowSeconds;
  }

  public Map<String, SceneRule> getScenes() {
    return scenes;
  }

  public void setScenes(Map<String, SceneRule> scenes) {
    this.scenes = scenes;
  }

  public SceneRule resolveScene(String scene) {
    if (scene == null || scenes == null) {
      return new SceneRule();
    }
    return scenes.getOrDefault(scene.trim().toUpperCase(), new SceneRule());
  }

  public static class SceneRule {
    /**
     * 该场景是否启用人机校验
     */
    private boolean enabled = true;

    /**
     * 默认挑战类型：IMAGE_NUMBER / SLIDER_PUZZLE / ITEM_CLICK
     */
    private String defaultType = "SLIDER_PUZZLE";

    /**
     * 触发模式：ALWAYS（每次必验） | RISK_THRESHOLD（达到阈值才触发）
     */
    private String triggerMode = "ALWAYS";

    /**
     * triggerMode=RISK_THRESHOLD 时窗口期内允许免验证的次数
     */
    private int riskThreshold = 2;

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    public String getDefaultType() {
      return defaultType;
    }

    public void setDefaultType(String defaultType) {
      this.defaultType = defaultType;
    }

    public String getTriggerMode() {
      return triggerMode;
    }

    public void setTriggerMode(String triggerMode) {
      this.triggerMode = triggerMode;
    }

    public int getRiskThreshold() {
      return riskThreshold;
    }

    public void setRiskThreshold(int riskThreshold) {
      this.riskThreshold = riskThreshold;
    }
  }
}
