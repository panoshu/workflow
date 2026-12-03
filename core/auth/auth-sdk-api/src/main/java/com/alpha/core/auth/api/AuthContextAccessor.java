package com.alpha.core.auth.api;

import java.util.Optional;

/**
 * 统一认证与权限上下文访问门面（屏蔽底层 Sa-Token 会话细节）。
 */
public interface AuthContextAccessor {

  Optional<AuthSessionContext> current();

  AuthSessionContext requireAuthenticated();

  boolean hasPermission(String permissionCode);

  void checkPermission(String permissionCode);

  /**
   * 判断当前会话是否具备任一指定权限码（默认委托 hasPermission）
   */
  default boolean hasAnyPermission(String... permissionCodes) {
    if (permissionCodes == null || permissionCodes.length == 0) {
      return true;
    }
    for (String code : permissionCodes) {
      if (hasPermission(code)) {
        return true;
      }
    }
    return false;
  }

  /**
   * 校验当前会话必须具备至少一个指定权限码
   */
  default void checkAnyPermission(String... permissionCodes) {
    if (!hasAnyPermission(permissionCodes)) {
      checkPermission(permissionCodes != null && permissionCodes.length > 0 ? permissionCodes[0] : "");
    }
  }

  void checkPlanScope(String targetPlanCode);
}
