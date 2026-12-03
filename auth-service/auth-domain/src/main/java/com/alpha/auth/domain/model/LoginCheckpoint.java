package com.alpha.auth.domain.model;

import com.alpha.core.auth.api.ChannelType;

import java.util.Map;
import java.util.Set;

/**
 * 登录流程合规检查点插槽接口（在凭据通过后、签发正式 Token 前依次执行）。
 * 新增校验环节（如 90 天人脸识别、首次协议签署、风控确认）只需新增实现 Bean。
 */
public interface LoginCheckpoint {

  /**
   * 执行顺序，数值越小越先执行
   */
  int order();

  /**
   * 检查点唯一编码（如 FACE_VERIFY / SIGN_AGREEMENT）
   */
  String checkpointCode();

  /**
   * 评估是否放行或挂起
   */
  CheckpointResult evaluate(LoginGateContext context);

  /**
   * 插槽执行上下文（携带 loginMode 以便按认证强度差异化控制检查点）
   */
  record LoginGateContext(
      ChannelType channel,
      String loginMode,
      AuthModels.SysUser user,
      AuthModels.CustomerChannelConfig customerConfig,
      boolean secondaryAuth,
      String preAuthToken,
      Set<String> completedCheckpoints) {

    public LoginGateContext(
        ChannelType channel,
        AuthModels.SysUser user,
        AuthModels.CustomerChannelConfig customerConfig,
        boolean secondaryAuth,
        String preAuthToken,
        Set<String> completedCheckpoints) {
      this(channel, null, user, customerConfig, secondaryAuth, preAuthToken, completedCheckpoints);
    }
  }

  /**
   * 插槽评估结果
   */
  record CheckpointResult(
      boolean passed,
      String challengeType,
      Map<String, Object> challengeData,
      String traceNote) {
    public static CheckpointResult ok(String traceNote) {
      return new CheckpointResult(true, null, Map.of(), traceNote);
    }

    public static CheckpointResult challenge(
        String challengeType, Map<String, Object> challengeData, String traceNote) {
      return new CheckpointResult(false, challengeType, challengeData, traceNote);
    }
  }
}
