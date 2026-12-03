package com.alpha.core.auth.starter;

import cn.dev33.satoken.config.SaTokenConfig;
import cn.dev33.satoken.stp.StpLogic;
import com.alpha.core.auth.api.ChannelType;

import java.util.EnumMap;
import java.util.Map;

/**
 * 三渠道多账号体系管理器：
 * internet / hq / branch 各自拥有独立的 StpLogic 与独立超时/互斥策略，Redis Key 物理隔离。
 */
public class StpChannelManager {

  /**
   * TokenSession 中存放当前认证上下文（含 activePlanCode、delegatedPlanCodes 等）的 Key
   */
  public static final String SESSION_KEY_CONTEXT = "ALPHA_AUTH_CTX";

  /**
   * TokenSession 中存放当前激活计划及 GLOBAL 生效权限码集合的 Key
   */
  public static final String SESSION_KEY_PERMISSIONS = "ALPHA_AUTH_PERMS";

  private final Map<ChannelType, StpLogic> logics = new EnumMap<>(ChannelType.class);

  public StpChannelManager() {
    logics.put(ChannelType.INTERNET, buildLogic(ChannelType.INTERNET, 1800, 900, false));
    logics.put(ChannelType.HQ, buildLogic(ChannelType.HQ, 28800, 3600, true));
    logics.put(ChannelType.BRANCH, buildLogic(ChannelType.BRANCH, 28800, 3600, false));
  }

  private static StpLogic buildLogic(
      ChannelType channel, long timeoutSec, long activeTimeoutSec, boolean concurrent) {
    StpLogic logic = new StpLogic(channel.name().toLowerCase());
    SaTokenConfig cfg = new SaTokenConfig();
    cfg.setTokenName(channel.tokenHeader());
    cfg.setTimeout(timeoutSec);
    cfg.setActiveTimeout(activeTimeoutSec);
    cfg.setIsConcurrent(concurrent);
    cfg.setIsShare(false);
    cfg.setIsReadCookie(false);
    cfg.setIsReadHeader(true);
    cfg.setTokenStyle("simple-uuid");
    logic.setConfig(cfg);
    return logic;
  }

  public StpLogic logic(ChannelType channel) {
    return logics.get(channel);
  }
}
