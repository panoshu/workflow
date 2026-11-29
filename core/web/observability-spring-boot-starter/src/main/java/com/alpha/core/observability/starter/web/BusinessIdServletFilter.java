package com.alpha.core.observability.starter.web;

import com.alpha.core.observability.api.BusinessIdContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Servlet 业务 ID 入站过滤器。
 *
 * <p>完整覆盖同步请求、GlobalExceptionHandler 异常处理阶段以及 Servlet Async 异步分派生命周期：
 * <ul>
 *   <li>每次容器线程退出 Filter 时无条件清理当前线程的 Scope（防止 ThreadLocal 泄漏）。</li>
 *   <li>遇到非法请求头直接在 Filter 边界返回 400 Bad Request。</li>
 * </ul>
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

  /**
   * 允许在 DispatcherType.ASYNC 重新分派时再次进入过滤器以重建当前异步线程的上下文。
   */
  @Override
  protected boolean shouldNotFilterAsyncDispatch() {
    return false;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String businessId;
    try {
      businessId = headerResolver.resolve(request);
    } catch (IllegalArgumentException ex) {
      response.sendError(HttpStatus.BAD_REQUEST.value(), ex.getMessage());
      return;
    }

    if (businessId != null) {
      closeExistingScope(request);
      BusinessIdContext.Scope scope = businessIdContext.openScope(businessId);
      attachRequestScope(request, scope);
    }

    try {
      filterChain.doFilter(request, response);
    } finally {
      // 无论同步结束、异常抛出还是开启 Servlet Async，容器线程离开 Filter 时必须无条件关闭 Scope，
      // 彻底释放当前线程的 OTel Context 与 SLF4J MDC；若后续发生 ASYNC dispatch，过滤器会再次进入重建。
      closeExistingScope(request);
    }
  }

  /**
   * 关闭当前请求已绑定的旧 Scope（在 bindToRequest 替换前调用，避免旧 Scope 覆盖新 MDC）。
   */
  public static void closeExistingScope(HttpServletRequest request) {
    Object oldAttr = request.getAttribute(SCOPE_ATTRIBUTE);
    if (oldAttr instanceof BusinessIdContext.Scope oldScope) {
      request.removeAttribute(SCOPE_ATTRIBUTE);
      oldScope.close();
    }
  }

  /**
   * 将新打开的 Scope 挂载到当前请求上，确保请求结束时由 Filter 自动释放。
   */
  public static void attachRequestScope(
      HttpServletRequest request, BusinessIdContext.Scope newScope) {
    request.setAttribute(SCOPE_ATTRIBUTE, newScope);
  }
}
