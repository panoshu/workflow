package com.alpha.core.observability.starter.web;

import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.TraceContextCodec;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.util.List;

/**
 * RestClient / RestTemplate 业务 ID 与追踪上下文出站传播拦截器。
 */
@RequiredArgsConstructor
public class BusinessIdClientHttpRequestInterceptor implements ClientHttpRequestInterceptor {

  private final BusinessIdContext businessIdContext;
  private final String headerName;

  @Override
  @NonNull
  public ClientHttpResponse intercept(
      @NonNull HttpRequest request, byte @NonNull [] body, ClientHttpRequestExecution execution) throws IOException {
    // 1. 显式写入业务 ID 请求头（同时兼容外部传入的 ID 与当前服务动态创建的 ID）
    businessIdContext
        .current()
        .ifPresent(businessId -> request.getHeaders().set(headerName, businessId));

    // 2. 注入 OpenTelemetry W3C 上下文（traceparent / baggage），保持分布式链路连续
    TraceContextCodec.inject()
        .forEach((key, value) -> request.getHeaders().putIfAbsent(key, List.of(value)));

    return execution.execute(request, body);
  }
}
