package com.alpha.core.observability.starter.web;

import com.alpha.core.observability.api.BusinessIdContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Servlet 业务 ID 入站过滤器。
 *
 * <p>完整覆盖同步请求、GlobalExceptionHandler 异常处理阶段以及 Servlet Async 异步分派生命周期：
 * <ul>
 *   <li>每次容器线程退出 Filter 时无条件清理当前线程的 Scope（防止 ThreadLocal 泄漏）。</li>
 *   <li>直接通过原生 HttpServletResponse 回写响应头，不依赖 RequestContextFilter 执行顺序。</li>
 *   <li>遇到非法请求头直接在 Filter 边界返回 400 Bad Request。</li>
 * </ul>
 */
@RequiredArgsConstructor
public class BusinessIdServletFilter extends OncePerRequestFilter {

  private static final String SCOPE_ATTRIBUTE =
      BusinessIdServletFilter.class.getName() + ".SCOPE";
  private static final String ACTIVE_ID_ATTRIBUTE =
      BusinessIdServletFilter.class.getName() + ".ACTIVE_ID";

  private final BusinessIdContext businessIdContext;
  private final BusinessIdHeaderResolver headerResolver;
  private final List<String> includePatterns;
  private final List<String> excludePatterns;
  private final String headerName;
  private final boolean writeResponseHeader;
  private final AntPathMatcher pathMatcher = new AntPathMatcher();

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = resolveApplicationPath(request);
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
  protected boolean shouldNotFilterAsyncDispatch() {
    return false;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String businessId = null;
    Object persistedId = request.getAttribute(ACTIVE_ID_ATTRIBUTE);
    if (persistedId instanceof String existingId) {
      businessId = existingId;
    } else {
      try {
        businessId = headerResolver.resolve(request);
      } catch (IllegalArgumentException ex) {
        response.sendError(HttpStatus.BAD_REQUEST.value(), ex.getMessage());
        return;
      }
    }

    if (businessId != null) {
      closeExistingScope(request);
      BusinessIdContext.Scope scope = businessIdContext.openScope(businessId);
      attachRequestScope(request, businessId, scope);

      // 直接使用原生 response 回写响应头（兜底 RequestContextHolder 未初始化的早期 Filter 阶段）
      if (writeResponseHeader && !response.isCommitted()) {
        response.setHeader(headerName, businessId);
      }
    }

    try {
      filterChain.doFilter(request, response);
    } finally {
      closeExistingScope(request);
    }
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

  public static void attachRequestScope(
      HttpServletRequest request, String businessId, BusinessIdContext.Scope newScope) {
    request.setAttribute(ACTIVE_ID_ATTRIBUTE, businessId);
    request.setAttribute(SCOPE_ATTRIBUTE, newScope);
  }

  private String resolveApplicationPath(HttpServletRequest request) {
    String uri = request.getRequestURI();
    String contextPath = request.getContextPath();
    if (StringUtils.hasText(contextPath) && uri.startsWith(contextPath)) {
      String stripped = uri.substring(contextPath.length());
      return stripped.isEmpty() ? "/" : stripped;
    }
    return uri;
  }
}
