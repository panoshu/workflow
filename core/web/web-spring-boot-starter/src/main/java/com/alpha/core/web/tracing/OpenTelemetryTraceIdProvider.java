package com.alpha.core.web.tracing;

import com.alpha.core.web.TraceIdProvider;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;

public final class OpenTelemetryTraceIdProvider implements TraceIdProvider {

  @Override
  public String currentTraceId() {
    SpanContext spanContext = Span.current().getSpanContext();
    if (!spanContext.isValid()) {
      return null;
    }
    return spanContext.getTraceId();
  }
}
