package com.alpha.core.captcha.provider;

import com.alpha.core.captcha.HumanChallengeProvider;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

/**
 * 策略 1：数字图形验证码（IMAGE_NUMBER）。
 */
public class ImageNumberChallengeProvider implements HumanChallengeProvider {

  public static final String TYPE_CODE = "IMAGE_NUMBER";
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String DIGITS = "23456789";

  @Override
  public String typeCode() {
    return TYPE_CODE;
  }

  @Override
  public ChallengeGenerated generate(String scene, String clientIp) {
    StringBuilder code = new StringBuilder(4);
    for (int i = 0; i < 4; i++) {
      code.append(DIGITS.charAt(RANDOM.nextInt(DIGITS.length())));
    }
    String answer = code.toString();
    String svg = buildSvg(answer);
    String dataUri =
        "data:image/svg+xml;base64,"
            + Base64.getEncoder().encodeToString(svg.getBytes(StandardCharsets.UTF_8));

    return new ChallengeGenerated(
        Map.of("imageDataUri", dataUri, "hint", "请输入图片中的 4 位数字"),
        Map.of("answer", answer),
        3);
  }

  @Override
  public boolean verify(Map<String, Object> secretData, Map<String, Object> submitPayload) {
    if (secretData == null || submitPayload == null) {
      return false;
    }
    String expected = String.valueOf(secretData.get("answer"));
    Object raw = submitPayload.get("code");
    if (raw == null) {
      return false;
    }
    return expected.equalsIgnoreCase(String.valueOf(raw).trim());
  }

  private String buildSvg(String code) {
    int lineY1 = 10 + RANDOM.nextInt(25);
    int lineY2 = 10 + RANDOM.nextInt(25);
    return "<svg xmlns='http://www.w3.org/2000/svg' width='120' height='40'>"
        + "<rect width='120' height='40' rx='4' fill='#f4f6f9'/>"
        + "<line x1='5' y1='" + lineY1 + "' x2='115' y2='" + lineY2 + "' stroke='#94a3b8' stroke-width='1.5'/>"
        + "<text x='18' y='28' font-family='monospace' font-size='22' font-weight='bold' letter-spacing='6' fill='#1e293b'>"
        + code
        + "</text></svg>";
  }
}
