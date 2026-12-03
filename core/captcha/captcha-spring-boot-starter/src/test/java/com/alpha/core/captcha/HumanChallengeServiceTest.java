package com.alpha.core.captcha;

import com.alpha.core.captcha.provider.ImageNumberChallengeProvider;
import com.alpha.core.captcha.provider.ItemClickChallengeProvider;
import com.alpha.core.captcha.provider.SliderPuzzleChallengeProvider;
import com.alpha.core.captcha.store.InMemoryCaptchaStoreAdapter;
import com.alpha.core.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HumanChallengeServiceTest {

  private CaptchaStorePort store;
  private HumanVerifyProperties props;
  private HumanChallengeService service;

  @BeforeEach
  void setUp() {
    store = new InMemoryCaptchaStoreAdapter();
    props = new HumanVerifyProperties();

    HumanVerifyProperties.SceneRule smsRule = new HumanVerifyProperties.SceneRule();
    smsRule.setEnabled(true);
    smsRule.setDefaultType(ImageNumberChallengeProvider.TYPE_CODE);
    props.getScenes().put("SMS_SEND", smsRule);

    HumanVerifyProperties.SceneRule downloadRule = new HumanVerifyProperties.SceneRule();
    downloadRule.setEnabled(true);
    downloadRule.setDefaultType(SliderPuzzleChallengeProvider.TYPE_CODE);
    downloadRule.setTriggerMode("RISK_THRESHOLD");
    downloadRule.setRiskThreshold(2);
    props.getScenes().put("FILE_DOWNLOAD", downloadRule);

    HumanVerifyProperties.SceneRule uploadRule = new HumanVerifyProperties.SceneRule();
    uploadRule.setEnabled(false);
    props.getScenes().put("FILE_UPLOAD", uploadRule);

    service =
        new HumanChallengeService(
            props,
            store,
            List.of(
                new ImageNumberChallengeProvider(),
                new SliderPuzzleChallengeProvider(),
                new ItemClickChallengeProvider()));
  }

  @Test
  void shouldVerifyImageNumberAndConsumePassTokenAtomically() {
    HumanChallengeService.ChallengeCreated created =
        service.createChallenge("SMS_SEND", "IMAGE_NUMBER", "10.0.0.1");
    assertThat(created.captchaType()).isEqualTo("IMAGE_NUMBER");
    assertThat(created.renderData().get("imageDataUri")).asString().startsWith("data:image/svg+xml;base64,");

    String answer =
        String.valueOf(store.findChallenge(created.challengeId()).orElseThrow().secretData().get("answer"));

    // 1. 输错一次允许重试
    HumanChallengeService.VerifyResult bad =
        service.verifyChallenge(created.challengeId(), "IMAGE_NUMBER", Map.of("code", "0000"), "10.0.0.1");
    assertThat(bad.passed()).isFalse();

    // 2. 输对签发 passToken
    HumanChallengeService.VerifyResult ok =
        service.verifyChallenge(created.challengeId(), "IMAGE_NUMBER", Map.of("code", answer), "10.0.0.1");
    assertThat(ok.passed()).isTrue();
    assertThat(ok.passToken()).isNotBlank();

    // 3. 场景匹配则原子消费放行；二次重放必须拦截
    service.assertAndConsumePassToken("SMS_SEND", ok.passToken(), "10.0.0.1");
    assertThatThrownBy(() -> service.assertAndConsumePassToken("SMS_SEND", ok.passToken(), "10.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).code())
        .isEqualTo("CAPTCHA_REQUIRED");
  }

  @Test
  void shouldRejectBotSliderTrackAndInvalidateChallengeImmediately() {
    HumanChallengeService.ChallengeCreated created =
        service.createChallenge("SMS_SEND", "SLIDER_PUZZLE", "10.0.0.2");
    int targetX =
        ((Number) store.findChallenge(created.challengeId()).orElseThrow().secretData().get("targetX")).intValue();

    // 耗时过短 (<120ms) 判定为机器脚本，且滑块单次失败即作废
    HumanChallengeService.VerifyResult bot =
        service.verifyChallenge(
            created.challengeId(),
            "SLIDER_PUZZLE",
            Map.of("x", targetX, "durationMs", 30, "track", List.of(Map.of("x", 0), Map.of("x", targetX))),
            "10.0.0.2");
    assertThat(bot.passed()).isFalse();
    assertThat(store.findChallenge(created.challengeId())).isEmpty();

    // 新拉挑战并提供正常人工轨迹可通过
    HumanChallengeService.ChallengeCreated created2 =
        service.createChallenge("SMS_SEND", "SLIDER_PUZZLE", "10.0.0.3");
    int targetX2 =
        ((Number) store.findChallenge(created2.challengeId()).orElseThrow().secretData().get("targetX")).intValue();
    HumanChallengeService.VerifyResult human =
        service.verifyChallenge(
            created2.challengeId(),
            "SLIDER_PUZZLE",
            Map.of(
                "x", targetX2 + 2,
                "durationMs", 420,
                "track", List.of(Map.of("x", 0), Map.of("x", 40), Map.of("x", targetX2 + 2))),
            "10.0.0.3");
    assertThat(human.passed()).isTrue();
  }

  @Test
  @SuppressWarnings("unchecked")
  void shouldVerifyItemClickAndEscalateRiskOnHighFrequency() {
    // 连续高频请求自动升级：1-2 次 IMAGE_NUMBER -> 3-4 次 SLIDER_PUZZLE -> 5+ 次 ITEM_CLICK
    assertThat(service.createChallenge("SMS_SEND", "IMAGE_NUMBER", "10.0.0.9").captchaType())
        .isEqualTo("IMAGE_NUMBER");
    assertThat(service.createChallenge("SMS_SEND", "IMAGE_NUMBER", "10.0.0.9").captchaType())
        .isEqualTo("IMAGE_NUMBER");
    assertThat(service.createChallenge("SMS_SEND", "IMAGE_NUMBER", "10.0.0.9").captchaType())
        .isEqualTo("SLIDER_PUZZLE");
    assertThat(service.createChallenge("SMS_SEND", "IMAGE_NUMBER", "10.0.0.9").captchaType())
        .isEqualTo("SLIDER_PUZZLE");
    HumanChallengeService.ChallengeCreated escalated =
        service.createChallenge("SMS_SEND", "IMAGE_NUMBER", "10.0.0.9");
    assertThat(escalated.captchaType()).isEqualTo("ITEM_CLICK");

    List<Map<String, Object>> targets =
        (List<Map<String, Object>>)
            store.findChallenge(escalated.challengeId()).orElseThrow().secretData().get("targets");
    HumanChallengeService.VerifyResult ok =
        service.verifyChallenge(escalated.challengeId(), "ITEM_CLICK", Map.of("points", targets), "10.0.0.9");
    assertThat(ok.passed()).isTrue();
  }

  @Test
  void shouldRespectSceneToggleAndRiskThresholdForDownloadAndUpload() {
    // FILE_UPLOAD disabled -> 直接放行
    service.assertAndConsumePassToken("FILE_UPLOAD", null, "10.0.0.5");

    // FILE_DOWNLOAD riskThreshold=2 -> 前两次免验，第三次强制人机验证
    service.assertAndConsumePassToken("FILE_DOWNLOAD", null, "10.0.0.5");
    service.assertAndConsumePassToken("FILE_DOWNLOAD", null, "10.0.0.5");
    assertThatThrownBy(() -> service.assertAndConsumePassToken("FILE_DOWNLOAD", null, "10.0.0.5"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).code())
        .isEqualTo("CAPTCHA_REQUIRED");
  }
}
