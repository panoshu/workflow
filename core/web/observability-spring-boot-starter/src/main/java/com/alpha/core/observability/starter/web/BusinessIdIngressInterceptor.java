package com.alpha.core.observability.starter.web;

import com.alpha.core.observability.api.BusinessIdContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

/**
 * Spring MVC 业务 ID 入站拦截器。
 *
 * <p>支持同步请求、异常退出以及 Servlet Async 异步分派生命周期的上下文作用域隔离。
 */
@RequiredArgsConstructor
public class BusinessIdIngressInterceptor implements AsyncHandlerInterceptor {

  private static final String SCOPE_ATTRIBUTE =
      BusinessIdIngressInterceptor.class.getName() + ".SCOPE";

  private final BusinessIdContext businessIdContext;
  private final BusinessIdHeaderResolver headerResolver;

  @Override
  public boolean preHandle(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    // 防止重复进入（例如同步阶段已打开且尚未关闭）
    if (request.getAttribute(SCOPE_ATTRIBUTE) != null) {
      return true;
    }

    String businessId = headerResolver.resolve(request);
    if (businessId == null) {
      return true;
    }

    BusinessIdContext.Scope scope = businessIdContext.openScope(businessId);
    request.setAttribute(SCOPE_ATTRIBUTE, scope);
    return true;
  }

  @Override
  public void afterCompletion(
      HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
    closeScope(request);
  }

  @Override
  public void afterConcurrentHandlingStarted(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    // Servlet Async 开始切换到异步线程前，必须释放当前容器线程的 Scope
    closeScope(request);
  }

  private void closeScope(HttpServletRequest request) {
    Object attr = request.getAttribute(SCOPE_ATTRIBUTE);
    if (attr instanceof BusinessIdContext.Scope scope) {
      request.removeAttribute(SCOPE_ATTRIBUTE);
      scope.close();
    }
  }
}
