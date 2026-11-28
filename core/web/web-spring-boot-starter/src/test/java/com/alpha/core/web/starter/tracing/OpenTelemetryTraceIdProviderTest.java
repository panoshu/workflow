package com.alpha.core.web.starter.tracing;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OpenTelemetryTraceIdProviderTest {

  @Test
  void missingSpanContextYieldsNullTraceId() {
    // 无 OTel 上下文（无 Agent/SDK 挂载）时 Span.current() 是无效 span，应返回 null 而不是抛错
    assertThat(new OpenTelemetryTraceIdProvider().currentTraceId()).isNull();
  }
}
