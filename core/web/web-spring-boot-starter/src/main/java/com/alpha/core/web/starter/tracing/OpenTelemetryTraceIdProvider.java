package com.alpha.core.web.starter.tracing;

import com.alpha.core.web.api.TraceIdProvider;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;

public final class OpenTelemetryTraceIdProvider implements TraceIdProvider {

  @Override
  public String currentTraceId() {
    SpanContext spanContext = Span.current().getSpanContext();
    return spanContext.isValid() ? spanContext.getTraceId() : null;
  }
}
