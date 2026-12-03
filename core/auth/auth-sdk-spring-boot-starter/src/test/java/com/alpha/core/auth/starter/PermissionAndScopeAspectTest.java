package com.alpha.core.auth.starter;

import com.alpha.core.auth.api.*;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("声明式权限校验切面与通配符匹配纯单元测试")
class PermissionAndScopeAspectTest {

  private static ErrorDefinition err(String c) {
    return new ErrorDefinition() {
      @Override
      public String code() {
        return c;
      }

      @Override
      public String message() {
        return c;
      }
    };
  }

  private static DemoEndpoint proxyWith(Set<String> perms, String activePlan) {
    AuthSessionContext ctx = new AuthSessionContext(
        ChannelType.INTERNET, "u-1", "u-1", null, activePlan, List.of("PLAN-DEL-1"), null);
    StubAuthContext auth = new StubAuthContext(perms, ctx);
    AspectJProxyFactory factory = new AspectJProxyFactory(new DemoEndpoint());
    factory.addAspect(new PermissionAspect(auth));
    factory.addAspect(new PlanScopeAspect(auth));
    return factory.getProxy();
  }

  @Test
  void shouldEnforceAllAndAnyPermissionModesAndWildcard() {
    // 经办岗：仅有 VIEW + APPLY，无 APPROVE
    DemoEndpoint opProxy = proxyWith(Set.of("ANNUITY_ENROLL:VIEW", "ANNUITY_ENROLL:APPLY"), "PLAN-ST-1");
    assertThat(opProxy.apply()).isEqualTo("applied");
    assertThat(opProxy.detail()).isEqualTo("detail");
    assertThatThrownBy(opProxy::approve).isInstanceOf(BusinessException.class);

    // 复核岗：仅有 VIEW + APPROVE，无 APPLY
    DemoEndpoint auditorProxy = proxyWith(Set.of("ANNUITY_ENROLL:VIEW", "ANNUITY_ENROLL:APPROVE"), "PLAN-ST-1");
    assertThat(auditorProxy.approve()).isEqualTo("approved");
    assertThat(auditorProxy.detail()).isEqualTo("detail");
    assertThatThrownBy(auditorProxy::apply).isInstanceOf(BusinessException.class);

    // 通配符匹配：ANNUITY_ENROLL:*
    DemoEndpoint adminProxy = proxyWith(Set.of("ANNUITY_ENROLL:*"), "PLAN-ST-1");
    assertThat(adminProxy.apply()).isEqualTo("applied");
    assertThat(adminProxy.approve()).isEqualTo("approved");
  }

  @Test
  void shouldEnforcePlanScopeViaSpel() {
    DemoEndpoint proxy = proxyWith(Set.of("ANNUITY_ENROLL:APPLY"), "PLAN-ST-1");
    assertThat(proxy.operateOnPlan("PLAN-ST-1")).isEqualTo("ok:PLAN-ST-1");
    assertThat(proxy.operateOnPlan("PLAN-DEL-1")).isEqualTo("ok:PLAN-DEL-1");
    assertThatThrownBy(() -> proxy.operateOnPlan("PLAN-OTHER-9")).isInstanceOf(BusinessException.class);
  }

  static class DemoEndpoint {
    @CheckPermission("ANNUITY_ENROLL:APPLY")
    public String apply() {
      return "applied";
    }

    @CheckPermission("ANNUITY_ENROLL:APPROVE")
    public String approve() {
      return "approved";
    }

    @CheckPermission(value = {"ANNUITY_ENROLL:VIEW", "ANNUITY_ENROLL:APPLY"}, mode = CheckPermission.Mode.ANY)
    public String detail() {
      return "detail";
    }

    @CheckPlanScope("#planCode")
    public String operateOnPlan(String planCode) {
      return "ok:" + planCode;
    }
  }

  static class StubAuthContext implements AuthContextAccessor {
    private final Set<String> perms;
    private final AuthSessionContext ctx;

    StubAuthContext(Set<String> perms, AuthSessionContext ctx) {
      this.perms = perms;
      this.ctx = ctx;
    }

    @Override
    public Optional<AuthSessionContext> current() {
      return Optional.ofNullable(ctx);
    }

    @Override
    public AuthSessionContext requireAuthenticated() {
      if (ctx == null) throw new BusinessException(err("WEB.0002"));
      return ctx;
    }

    @Override
    public boolean hasPermission(String permissionCode) {
      return SaTokenAuthContextAccessor.matchesAnyPermission(perms, permissionCode);
    }

    @Override
    public void checkPermission(String permissionCode) {
      if (!hasPermission(permissionCode)) {
        throw new BusinessException(err("WEB.0003"));
      }
    }

    @Override
    public void checkPlanScope(String targetPlanCode) {
      if (!requireAuthenticated().isPlanAllowed(targetPlanCode)) {
        throw new BusinessException(err("AUTH_403_PLAN"));
      }
    }
  }
}
