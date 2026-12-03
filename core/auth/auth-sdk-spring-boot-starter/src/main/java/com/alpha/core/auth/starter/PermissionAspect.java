package com.alpha.core.auth.starter;

import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.CheckPermission;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.annotation.AnnotatedElementUtils;

/**
 * 声明式细粒度权限校验切面：支持方法级优先于类级的 {@link CheckPermission} 拦截。
 */
@Aspect
public class PermissionAspect {

  private final AuthContextAccessor authContext;

  public PermissionAspect(AuthContextAccessor authContext) {
    this.authContext = authContext;
  }

  @Before("@annotation(com.alpha.core.auth.api.CheckPermission) || @within(com.alpha.core.auth.api.CheckPermission)")
  public void verifyPermission(JoinPoint jp) {
    MethodSignature sig = (MethodSignature) jp.getSignature();
    CheckPermission ann = AnnotatedElementUtils.findMergedAnnotation(sig.getMethod(), CheckPermission.class);
    if (ann == null) {
      ann = AnnotatedElementUtils.findMergedAnnotation(jp.getTarget().getClass(), CheckPermission.class);
    }
    if (ann == null || ann.value().length == 0) {
      return;
    }
    if (ann.mode() == CheckPermission.Mode.ANY) {
      authContext.checkAnyPermission(ann.value());
    } else {
      for (String code : ann.value()) {
        authContext.checkPermission(code);
      }
    }
  }
}
