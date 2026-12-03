package com.alpha.core.captcha;

import com.alpha.core.captcha.provider.ItemClickChallengeProvider;
import com.alpha.core.captcha.provider.SliderPuzzleChallengeProvider;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;

import java.util.*;

/**
 * 统一可插拔人机校验核心服务：
 * <ul>
 *   <li>支持按场景（SMS_SEND、FILE_DOWNLOAD、FILE_UPLOAD 等）动态决策验证类型（数字、滑块、点选）；</li>
 *   <li>支持高频访问自动升级风控强度（数字 -> 滑块 -> 物品点选）；</li>
 *   <li>核验通过后签发一次性 {@code captchaPassToken}，业务接口原子消费，彻底解耦业务与具体验证方式。</li>
 * </ul>
 */
public class HumanChallengeService {

  private final HumanVerifyProperties properties;
  private final CaptchaStorePort store;
  private final Map<String, HumanChallengeProvider> providersByType;

  public HumanChallengeService(
      HumanVerifyProperties properties,
      CaptchaStorePort store,
      List<HumanChallengeProvider> providers) {
    this.properties = properties;
    this.store = store;
    this.providersByType = new LinkedHashMap<>();
    if (providers != null) {
      for (HumanChallengeProvider p : providers) {
        this.providersByType.put(p.typeCode().toUpperCase(), p);
      }
    }
  }

  private static String normalizeScene(String scene) {
    return (scene == null || scene.isBlank()) ? "DEFAULT" : scene.trim().toUpperCase();
  }

  private static String safeIp(String ip) {
    return (ip == null || ip.isBlank()) ? "UNKNOWN" : ip.trim();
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

  public ChallengeCreated createChallenge(String scene, String preferredType, String clientIp) {
    String normScene = normalizeScene(scene);
    String type = selectChallengeType(normScene, preferredType, clientIp);
    HumanChallengeProvider provider = providersByType.get(type);
    if (provider == null) {
      throw new BusinessException(err("CAPTCHA_TYPE_UNSUPPORTED", "不支持的人机验证类型: " + type));
    }

    HumanChallengeProvider.ChallengeGenerated generated = provider.generate(normScene, clientIp);
    String challengeId = "CAP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    store.saveChallenge(
        new CaptchaStorePort.ChallengeRecord(
            challengeId,
            normScene,
            type,
            clientIp,
            generated.secretData(),
            generated.maxAttempts()),
        properties.getChallengeTtlSeconds());

    return new ChallengeCreated(
        challengeId, normScene, type, properties.getChallengeTtlSeconds(), generated.renderData());
  }

  public VerifyResult verifyChallenge(
      String challengeId, String captchaType, Map<String, Object> payload, String clientIp) {
    if (challengeId == null || challengeId.isBlank()) {
      throw new BusinessException(err("CAPTCHA_CHALLENGE_MISSING", "缺少人机挑战编号 challengeId"));
    }
    Optional<CaptchaStorePort.ChallengeRecord> opt = store.findChallenge(challengeId);
    if (opt.isEmpty()) {
      return new VerifyResult(false, null, 0, "人机挑战不存在或已过期，请刷新重试");
    }
    CaptchaStorePort.ChallengeRecord record = opt.get();
    if (captchaType != null
        && !captchaType.isBlank()
        && !record.captchaType().equalsIgnoreCase(captchaType)) {
      return new VerifyResult(false, null, 0, "验证类型与挑战不匹配");
    }
    HumanChallengeProvider provider = providersByType.get(record.captchaType());
    if (provider == null) {
      store.deleteChallenge(challengeId);
      return new VerifyResult(false, null, 0, "人机校验处理器不可用");
    }

    boolean ok = provider.verify(record.secretData(), payload);
    if (!ok) {
      int attempts = store.incrementAttempts(challengeId, properties.getChallengeTtlSeconds());
      if (attempts >= record.maxAttempts()) {
        store.deleteChallenge(challengeId);
        return new VerifyResult(false, null, 0, "人机验证未通过且已失效，请重新获取");
      }
      return new VerifyResult(false, null, 0, "人机验证未通过，请重试");
    }

    // 校验通过后立即销毁 challengeId，签发一次性 passToken
    store.deleteChallenge(challengeId);
    String passToken = "PASS-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    store.savePassToken(
        new CaptchaStorePort.PassTokenRecord(passToken, record.scene(), clientIp),
        properties.getPassTokenTtlSeconds());

    return new VerifyResult(true, passToken, properties.getPassTokenTtlSeconds(), "人机校验通过");
  }

  /**
   * 由业务接口或 @RequireHumanVerify 切面调用，原子校验并消费一次性 passToken。
   */
  public void assertAndConsumePassToken(String scene, String passToken, String clientIp) {
    String normScene = normalizeScene(scene);
    HumanVerifyProperties.SceneRule rule = properties.resolveScene(normScene);
    if (!properties.isEnabled() || !rule.isEnabled()) {
      return;
    }
    if ("RISK_THRESHOLD".equalsIgnoreCase(rule.getTriggerMode())) {
      int count =
          store.incrementRiskCounter(
              "gate:" + normScene + ":" + safeIp(clientIp), properties.getRiskWindowSeconds());
      if (count <= rule.getRiskThreshold()) {
        return;
      }
    }

    if (passToken == null || passToken.isBlank()) {
      throw new BusinessException(err("CAPTCHA_REQUIRED", "请先完成人机安全验证"))
          .withContext("scene", normScene)
          .withContext("suggestedType", rule.getDefaultType());
    }

    Optional<CaptchaStorePort.PassTokenRecord> consumed = store.consumePassToken(passToken);
    if (consumed.isEmpty() || !normScene.equals(consumed.get().scene())) {
      throw new BusinessException(err("CAPTCHA_REQUIRED", "人机验证凭证无效或已过期，请重新验证"))
          .withContext("scene", normScene)
          .withContext("suggestedType", rule.getDefaultType());
    }
  }

  private String selectChallengeType(String scene, String preferredType, String clientIp) {
    HumanVerifyProperties.SceneRule rule = properties.resolveScene(scene);
    int risk =
        store.incrementRiskCounter(
            "challenge:" + scene + ":" + safeIp(clientIp), properties.getRiskWindowSeconds());
    // 动态风控自适应升级：高频请求自动升级到更强的人机交互形式
    if (risk >= 5 && providersByType.containsKey(ItemClickChallengeProvider.TYPE_CODE)) {
      return ItemClickChallengeProvider.TYPE_CODE;
    }
    if (risk >= 3 && providersByType.containsKey(SliderPuzzleChallengeProvider.TYPE_CODE)) {
      return SliderPuzzleChallengeProvider.TYPE_CODE;
    }
    if (preferredType != null
        && !preferredType.isBlank()
        && providersByType.containsKey(preferredType.trim().toUpperCase())) {
      return preferredType.trim().toUpperCase();
    }
    String configured = rule.getDefaultType();
    return (configured != null && !configured.isBlank())
        ? configured.trim().toUpperCase()
        : SliderPuzzleChallengeProvider.TYPE_CODE;
  }

  public record ChallengeCreated(
      String challengeId,
      String scene,
      String captchaType,
      long expiresInSeconds,
      Map<String, Object> renderData) {
  }

  public record VerifyResult(
      boolean passed,
      String passToken,
      long expiresInSeconds,
      String message) {
  }
}
