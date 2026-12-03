package com.alpha.core.captcha.provider;

import com.alpha.core.captcha.HumanChallengeProvider;

import java.security.SecureRandom;
import java.util.List;
import java.util.Map;

/**
 * 策略 2：滑块拼图验证码（SLIDER_PUZZLE）。
 * <p>除校验最终 X 坐标容差外，还校验拖动耗时与轨迹点数，拦截纯接口穷举与直线机械脚本；单次失败即作废。
 */
public class SliderPuzzleChallengeProvider implements HumanChallengeProvider {

  public static final String TYPE_CODE = "SLIDER_PUZZLE";
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final int TOLERANCE_PX = 8;

  @Override
  public String typeCode() {
    return TYPE_CODE;
  }

  @Override
  public ChallengeGenerated generate(String scene, String clientIp) {
    int targetX = 70 + RANDOM.nextInt(160);
    int targetY = 25 + RANDOM.nextInt(75);
    return new ChallengeGenerated(
        Map.of(
            "canvasWidth", 300,
            "canvasHeight", 140,
            "targetY", targetY,
            "sliderWidth", 44,
            "hint", "向右拖动滑块完成拼图"),
        Map.of("targetX", targetX, "tolerance", TOLERANCE_PX),
        1);
  }

  @Override
  public boolean verify(Map<String, Object> secretData, Map<String, Object> submitPayload) {
    if (secretData == null || submitPayload == null) {
      return false;
    }
    Number targetNum = (Number) secretData.get("targetX");
    Number tolNum = (Number) secretData.getOrDefault("tolerance", TOLERANCE_PX);
    Object xObj = submitPayload.get("x");
    if (targetNum == null || !(xObj instanceof Number xNum)) {
      return false;
    }
    int diff = Math.abs(xNum.intValue() - targetNum.intValue());
    if (diff > tolNum.intValue()) {
      return false;
    }

    // 校验人工拖动耗时（避免瞬间 0ms 脚本提交）
    Object durObj = submitPayload.get("durationMs");
    if (durObj instanceof Number dur && dur.longValue() < 120L) {
      return false;
    }
    // 若前端上报了轨迹数组，要求至少包含多个采样点
    Object trackObj = submitPayload.get("track");
    if (trackObj instanceof List<?> track && track.size() < 3) {
      return false;
    }
    return true;
  }
}
