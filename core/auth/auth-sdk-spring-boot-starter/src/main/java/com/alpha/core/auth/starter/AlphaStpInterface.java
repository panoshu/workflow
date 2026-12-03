package com.alpha.core.auth.starter;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpInterface;
import cn.dev33.satoken.stp.StpLogic;
import com.alpha.core.auth.api.ChannelType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Sa-Token 多渠道权限数据源适配器：
 * 从当前登录渠道对应的 TokenSession 中读取 auth-service 实时计算并写入的权限码集合，
 * 确保同一账号在切换计划（activePlanCode 变化）或网点二次授权后权限即时生效。
 */
public class AlphaStpInterface implements StpInterface {

  private final StpChannelManager channelManager;

  public AlphaStpInterface(StpChannelManager channelManager) {
    this.channelManager = channelManager;
  }

  @Override
  @SuppressWarnings("unchecked")
  public List<String> getPermissionList(Object loginId, String loginType) {
    if (loginType == null) {
      return List.of();
    }
    try {
      ChannelType channel = ChannelType.valueOf(loginType.trim().toUpperCase());
      StpLogic logic = channelManager.logic(channel);
      if (logic == null || !logic.isLogin()) {
        return List.of();
      }
      SaSession tokenSession = logic.getTokenSession();
      if (tokenSession == null) {
        return List.of();
      }
      Object raw = tokenSession.get(StpChannelManager.SESSION_KEY_PERMISSIONS);
      if (raw instanceof Collection<?> col) {
        List<String> perms = new ArrayList<>(col.size());
        for (Object item : col) {
          if (item != null) {
            perms.add(String.valueOf(item));
          }
        }
        return perms;
      }
    } catch (Exception ignored) {
      // 未识别渠道或无有效会话时返回空集合（fail-closed）
    }
    return List.of();
  }

  @Override
  public List<String> getRoleList(Object loginId, String loginType) {
    return List.of();
  }
}
