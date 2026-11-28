package com.alpha.core.observability.starter.async;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

import java.util.Map;

/**
 * 异步任务上下文传播装饰器：同时传播 OpenTelemetry Context（含 Trace 与 Baggage）和 SLF4J MDC。
 */
public class OtelContextTaskDecorator implements TaskDecorator {

  @Override
  public Runnable decorate(Runnable runnable) {
    Context capturedOtelContext = Context.current();
    Map<String, String> capturedMdc = MDC.getCopyOfContextMap();

    return () -> {
      Map<String, String> previousMdc = MDC.getCopyOfContextMap();
      if (capturedMdc != null) {
        MDC.setContextMap(capturedMdc);
      } else {
        MDC.clear();
      }

      try (Scope ignored = capturedOtelContext.makeCurrent()) {
        runnable.run();
      } finally {
        if (previousMdc != null) {
          MDC.setContextMap(previousMdc);
        } else {
          MDC.clear();
        }
      }
    };
  }
}
