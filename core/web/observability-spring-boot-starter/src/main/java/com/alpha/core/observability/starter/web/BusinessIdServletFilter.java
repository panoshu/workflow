package com.alpha.core.observability.starter.web;

import com.alpha.core.observability.api.BusinessIdContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Servlet 业务 ID 入站过滤器。
 *
 * <p>相比 HandlerInterceptor，Filter 的 finally 块包裹整个请求生命周期（包含 GlobalExceptionHandler
 * 异常捕获与响应写出阶段），确保异常日志与异常响应头始终携带完整的业务 ID。
 */
@RequiredArgsConstructor
public class BusinessIdServletFilter extends OncePerRequestFilter {

  private static final String SCOPE_ATTRIBUTE =
      BusinessIdServletFilter.class.getName() + ".SCOPE";

  private final BusinessIdContext businessIdContext;
  private final BusinessIdHeaderResolver headerResolver;
  private final List<String> includePatterns;
  private final List<String> excludePatterns;
  private final AntPathMatcher pathMatcher = new AntPathMatcher();

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI();
    if (excludePatterns != null
        && excludePatterns.stream().anyMatch(p -> pathMatcher.match(p, path))) {
      return true;
    }
    if (includePatterns != null && !includePatterns.isEmpty()) {
      return includePatterns.stream().noneMatch(p -> pathMatcher.match(p, path));
    }
    return false;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String businessId = headerResolver.resolve(request);
    if (businessId != null) {
      BusinessIdContext.Scope scope = businessIdContext.openScope(businessId);
      request.setAttribute(SCOPE_ATTRIBUTE, scope);
    }

    try {
      filterChain.doFilter(request, response);
    } finally {
      // 只有当请求不再处于异步挂起状态时才清理 Scope（Servlet Async 交由异步分派结束清理）
      if (!isAsyncStarted(request)) {
        closeScope(request);
      }
    }
  }

  /**
   * 在当前请求内安全替换或绑定新的业务 ID Scope（供 OtelBusinessIdContext.bindToRequest 调用）。
   */
  public static void replaceRequestScope(
      HttpServletRequest request, BusinessIdContext.Scope newScope) {
    Object oldAttr = request.getAttribute(SCOPE_ATTRIBUTE);
    if (oldAttr instanceof BusinessIdContext.Scope oldScope) {
      oldScope.close();
    }
    request.setAttribute(SCOPE_ATTRIBUTE, newScope);
  }

  public static void closeExistingScope(HttpServletRequest request) {
    Object oldAttr = request.getAttribute(SCOPE_ATTRIBUTE);
    if (oldAttr instanceof BusinessIdContext.Scope oldScope) {
      request.removeAttribute(SCOPE_ATTRIBUTE);
      oldScope.close();
    }
  }

  public static void attachRequestScope(
      HttpServletRequest request, BusinessIdContext.Scope newScope) {
    request.setAttribute(SCOPE_ATTRIBUTE, newScope);
  }

  private static void closeScope(HttpServletRequest request) {
    Object attr = request.getAttribute(SCOPE_ATTRIBUTE);
    if (attr instanceof BusinessIdContext.Scope scope) {
      request.removeAttribute(SCOPE_ATTRIBUTE);
      scope.close();
    }
  }
}
