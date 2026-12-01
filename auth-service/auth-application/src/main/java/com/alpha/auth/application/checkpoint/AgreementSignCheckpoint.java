package com.alpha.auth.application.checkpoint;

import com.alpha.auth.domain.model.AuthModels;
import com.alpha.auth.domain.model.LoginCheckpoint;
import com.alpha.core.auth.api.ChannelType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 登录检查点插槽 2：企业首次登录或服务协议版本更新后强制签署协议。
 */
@Component
public class AgreementSignCheckpoint implements LoginCheckpoint {

  private final String latestVersion;

  public AgreementSignCheckpoint(
      @Value("${alpha.auth.latest-agreement-version:v1.0}") String latestVersion) {
    this.latestVersion = latestVersion;
  }

  @Override
  public int order() {
    return 20;
  }

  @Override
  public String checkpointCode() {
    return "SIGN_AGREEMENT";
  }

  @Override
  public CheckpointResult evaluate(LoginGateContext ctx) {
    if (ctx.channel() != ChannelType.INTERNET || ctx.secondaryAuth()) {
      return CheckpointResult.ok("非互联网主登录，跳过协议签署检查点");
    }
    if (ctx.completedCheckpoints() != null && ctx.completedCheckpoints().contains(checkpointCode())) {
      return CheckpointResult.ok("本次预认证已完成协议签署");
    }
    AuthModels.CustomerChannelConfig cfg = ctx.customerConfig();
    if (cfg != null && latestVersion.equals(cfg.acceptedAgreementVersion())) {
      return CheckpointResult.ok("企业服务协议已签署最新版(" + latestVersion + ")");
    }
    String customerCode = ctx.user().customerCode();
    return CheckpointResult.challenge(
        checkpointCode(),
        Map.of(
            "customerCode", customerCode == null ? "" : customerCode,
            "agreementVersion", latestVersion,
            "title", "企业年金网上服务协议（" + latestVersion + "）",
            "summary", "贵司首次接入或服务协议已升级至 " + latestVersion + "，首位登录经办人签署确认后方可进入系统。"),
        "触发企业服务协议签署挂起(version=" + latestVersion + ")");
  }
}
