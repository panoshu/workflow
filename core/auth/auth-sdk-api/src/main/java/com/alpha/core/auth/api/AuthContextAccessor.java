package com.alpha.core.auth.api;

import java.util.Optional;

public interface AuthContextAccessor {

  Optional<AuthSessionContext> current();

  AuthSessionContext requireAuthenticated();

  boolean hasPermission(String permissionCode);

  void checkPermission(String permissionCode);

  void checkPlanScope(String targetPlanCode);
}
