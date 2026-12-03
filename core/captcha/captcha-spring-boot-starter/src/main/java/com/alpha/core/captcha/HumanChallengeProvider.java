package com.alpha.core.captcha;

import java.util.Map;

/**
 * 可插拔人机校验策略扩展点（SPI）：
 * <p>新增任何验证形态（如数字图形、滑块拼图、物品点选、第三方云无感验证）只需新增实现 Bean，
 * 主业务接口（发短信、下载、上传）仅消费一次性 {@code captchaPassToken}，零代码耦合。
 */
public interface HumanChallengeProvider {

  /**
   * 唯一挑战类型编码，如 IMAGE_NUMBER / SLIDER_PUZZLE / ITEM_CLICK
   */
  String typeCode();

  /**
   * 生成人机挑战数据（前端渲染载荷 + 服务端校验密文 + 最大允许试错次数）
   */
  ChallengeGenerated generate(String scene, String clientIp);

  /**
   * 核验前端提交答案与行为轨迹
   */
  boolean verify(Map<String, Object> secretData, Map<String, Object> submitPayload);

  record ChallengeGenerated(
      Map<String, Object> renderData,
      Map<String, Object> secretData,
      int maxAttempts) {
  }
}
