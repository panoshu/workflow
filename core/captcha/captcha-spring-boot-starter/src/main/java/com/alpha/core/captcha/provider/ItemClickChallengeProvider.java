package com.alpha.core.captcha.provider;

import com.alpha.core.captcha.HumanChallengeProvider;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 策略 3：图片物品/文字按序点选验证码（ITEM_CLICK）。
 * <p>高风险风控升级形态：生成 3 个待点选目标坐标，要求前端按序点选且落在容差半径内；单次失败即作废。
 */
public class ItemClickChallengeProvider implements HumanChallengeProvider {

  public static final String TYPE_CODE = "ITEM_CLICK";
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final List<String> ITEM_POOL = List.of("公章", "印泥", "支票", "合同", "盾牌", "钥匙");
  private static final int TOLERANCE_PX = 24;

  @Override
  public String typeCode() {
    return TYPE_CODE;
  }

  @Override
  public ChallengeGenerated generate(String scene, String clientIp) {
    List<String> pool = new ArrayList<>(ITEM_POOL);
    Collections.shuffle(pool, RANDOM);
    List<String> selected = pool.subList(0, 3);

    List<Map<String, Object>> targets = new ArrayList<>();
    List<Map<String, Object>> displayItems = new ArrayList<>();
    for (int i = 0; i < selected.size(); i++) {
      int x = 40 + i * 90 + RANDOM.nextInt(30);
      int y = 35 + RANDOM.nextInt(70);
      String label = selected.get(i);
      targets.add(Map.of("label", label, "x", x, "y", y));
      displayItems.add(Map.of("label", label, "x", x, "y", y));
    }

    return new ChallengeGenerated(
        Map.of(
            "canvasWidth", 300,
            "canvasHeight", 140,
            "promptLabels", selected,
            "items", displayItems,
            "hint", "请按顺序点击图片中的：" + String.join("、", selected)),
        Map.of("targets", targets, "tolerance", TOLERANCE_PX),
        1);
  }

  @Override
  @SuppressWarnings("unchecked")
  public boolean verify(Map<String, Object> secretData, Map<String, Object> submitPayload) {
    if (secretData == null || submitPayload == null) {
      return false;
    }
    List<Map<String, Object>> targets = (List<Map<String, Object>>) secretData.get("targets");
    Object pointsObj = submitPayload.get("points");
    if (targets == null || !(pointsObj instanceof List<?> points) || points.size() != targets.size()) {
      return false;
    }
    int tol = ((Number) secretData.getOrDefault("tolerance", TOLERANCE_PX)).intValue();
    for (int i = 0; i < targets.size(); i++) {
      if (!(points.get(i) instanceof Map<?, ?> pt)) {
        return false;
      }
      Object pxObj = pt.get("x");
      Object pyObj = pt.get("y");
      if (!(pxObj instanceof Number px) || !(pyObj instanceof Number py)) {
        return false;
      }
      int tx = ((Number) targets.get(i).get("x")).intValue();
      int ty = ((Number) targets.get(i).get("y")).intValue();
      int dx = px.intValue() - tx;
      int dy = py.intValue() - ty;
      if (dx * dx + dy * dy > tol * tol) {
        return false;
      }
    }
    return true;
  }
}
