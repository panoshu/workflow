package com.alpha.core.web.starter.autoconfigure;

import com.alpha.core.web.api.TraceIdProvider;
import com.alpha.core.web.starter.ApiResponseAdvice;
import com.alpha.core.web.starter.tracing.OpenTelemetryTraceIdProvider;
import io.opentelemetry.api.trace.Span;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * TracingAutoConfiguration
 *
 * @author <a href="mailto: admin@panoshu.top">panoshu</a>
 * @since 2026/11/24 16:46
 */
@Configuration
@ConditionalOnWebApplication(
    type = ConditionalOnWebApplication.Type.SERVLET
)
@ConditionalOnClass({
    Span.class,
    ResponseBodyAdvice.class
})
public class TracingAutoConfiguration {

  /**
   * 默认使用 OpenTelemetry Java Agent 提供的当前上下文。
   *
   * <p>允许业务项目通过自定义 TraceIdProvider 替换。
   */
  @Bean
  @ConditionalOnMissingBean(TraceIdProvider.class)
  public TraceIdProvider traceIdProvider() {
    return new OpenTelemetryTraceIdProvider();
  }

  @Bean
  @ConditionalOnMissingBean(ApiResponseAdvice.class)
  public ApiResponseAdvice apiResponseAdvice(
      TraceIdProvider traceIdProvider) {
    return new ApiResponseAdvice(traceIdProvider);
  }
}
