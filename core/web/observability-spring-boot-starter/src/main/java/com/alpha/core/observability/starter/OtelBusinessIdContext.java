package com.alpha.core.observability.starter;

import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.BusinessIdValidator;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.util.ClassUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 基于原生 OpenTelemetry API 的 {@link BusinessIdContext} 实现。
 *
 * <p>特性：
 * <ul>
 *   <li>无额外自定义 ThreadLocal，完全复用 OpenTelemetry Context 作用域栈。</li>
 *   <li>天然支持嵌套调用（内层关闭后精确恢复外层 Baggage 与 SLF4J MDC）。</li>
 *   <li>与外部 -javaagent 探针无缝协同，自动随 W3C baggage 跨服务传播。</li>
 * </ul>
 */
@RequiredArgsConstructor
public class OtelBusinessIdContext implements BusinessIdContext {

  private static final boolean SERVLET_WEB_PRESENT =
      ClassUtils.isPresent(
          "org.springframework.web.context.request.ServletRequestAttributes",
          OtelBusinessIdContext.class.getClassLoader());

  private final String headerName;
  private final boolean writeResponseHeader;

  @Override
  public <T> T callWith(String businessId, Supplier<T> action) {
    Objects.requireNonNull(action, "action 不能为 null");
    try (Scope ignored = openScope(businessId)) {
      return action.get();
    }
  }

  @Override
  public Optional<String> current() {
    String value = Baggage.current().getEntryValue(BusinessIdValidator.BAGGAGE_KEY);
    if (BusinessIdValidator.isValid(value)) {
      return Optional.of(value);
    }
    // 兜底检查 MDC（应对某些未传递 OTel Context 但传递了 MDC 的场景）
    String mdcValue = MDC.get(BusinessIdValidator.MDC_KEY);
    return BusinessIdValidator.isValid(mdcValue) ? Optional.of(mdcValue) : Optional.empty();
  }

  @Override
  public Scope openScope(String businessId) {
    String validId = BusinessIdValidator.requireValid(businessId);

    // 1. 构建新的 OTel Baggage 并激活（返回可嵌套恢复的 Scope）
    Baggage updatedBaggage =
        Baggage.current().toBuilder().put(BusinessIdValidator.BAGGAGE_KEY, validId).build();
    io.opentelemetry.context.Scope otelScope = updatedBaggage.makeCurrent();

    // 2. 染色当前 Span，便于 APM 平台直接按 business.id 检索
    Span.current().setAttribute(BusinessIdValidator.SPAN_ATTRIBUTE_KEY, validId);

    // 3. 同步更新 SLF4J MDC 并记录进入前的旧值，确保嵌套退出时精确恢复
    String previousMdc = MDC.get(BusinessIdValidator.MDC_KEY);
    MDC.put(BusinessIdValidator.MDC_KEY, validId);

    // 4. 若处于 Servlet 请求上下文中，自动回写响应头供前端统一捕获
    if (writeResponseHeader && SERVLET_WEB_PRESENT) {
      ServletResponseHeaderWriter.tryWrite(headerName, validId);
    }

    return () -> {
      try {
        if (previousMdc == null) {
          MDC.remove(BusinessIdValidator.MDC_KEY);
        } else {
          MDC.put(BusinessIdValidator.MDC_KEY, previousMdc);
        }
      } finally {
        otelScope.close();
      }
    };
  }

  /**
   * 内部静态隔离类：仅在存在 spring-web 类路径时加载，防止纯非 Web 服务触发 NoClassDefFoundError。
   */
  private static final class ServletResponseHeaderWriter {
    static void tryWrite(String headerName, String value) {
      if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
        HttpServletResponse response = attrs.getResponse();
        if (response != null && !response.isCommitted()) {
          response.setHeader(headerName, value);
        }
      }
    }
  }
}
