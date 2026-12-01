package com.alpha.auth.application.checkpoint;

import com.alpha.auth.domain.model.AuthModels;
import com.alpha.auth.domain.model.LoginCheckpoint;
import com.alpha.core.auth.api.ChannelType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * 登录检查点插槽 1：互联网渠道 90 天定期人脸识别核验。
 * 若距离上次人脸验证超过 90 天（或从未验证），调用外部人脸系统生成二维码并挂起登录，等待回调推进。
 */
@Component
public class FaceVerificationCheckpoint implements LoginCheckpoint {

  private final AuthModels.FaceVerificationPort facePort;
  private final long validDays;

  public FaceVerificationCheckpoint(
      AuthModels.FaceVerificationPort facePort,
      @Value("${alpha.auth.face-verify-interval-days:90}") long validDays) {
    this.facePort = facePort;
    this.validDays = validDays;
  }

  @Override
  public int order() {
    return 10;
  }

  @Override
  public String checkpointCode() {
    return "FACE_VERIFY";
  }

  @Override
  public CheckpointResult evaluate(LoginGateContext ctx) {
    if (ctx.channel() != ChannelType.INTERNET || ctx.secondaryAuth()) {
      return CheckpointResult.ok("非互联网主登录，跳过人脸检查点");
    }
    if (ctx.completedCheckpoints() != null && ctx.completedCheckpoints().contains(checkpointCode())) {
      return CheckpointResult.ok("本次预认证已完成人脸校验");
    }
    Instant last = ctx.user().lastFaceVerifiedAt();
    if (last != null && Duration.between(last, Instant.now()).toDays() < validDays) {
      return CheckpointResult.ok("人脸有效期校验通过(未超" + validDays + "天)");
    }
    AuthModels.FaceChallenge challenge = facePort.createFaceChallenge(ctx.user().userId(), ctx.channel());
    return CheckpointResult.challenge(
        checkpointCode(),
        Map.of(
            "challengeId", challenge.challengeId(),
            "qrCodeUrl", challenge.qrCodeUrl(),
            "intervalDays", validDays,
            "message", "距离上次人脸识别已超过 " + validDays + " 天，请使用小程序扫码完成人脸验证"),
        "触发90天人脸识别挂起(challengeId=" + challenge.challengeId() + ")");
  }
}
