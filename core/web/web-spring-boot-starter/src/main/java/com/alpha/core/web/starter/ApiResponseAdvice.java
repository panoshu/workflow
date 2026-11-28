package com.alpha.core.web.starter;

import com.alpha.core.web.api.ApiResult;
import com.alpha.core.web.api.TraceIdProvider;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

@RequiredArgsConstructor
@ControllerAdvice
public final class ApiResponseAdvice implements ResponseBodyAdvice<Object> {

  private final TraceIdProvider traceIdProvider;

  @Override
  public boolean supports(
      @NonNull MethodParameter returnType,
      @NonNull Class<? extends HttpMessageConverter<?>> converterType) {
    // 统一检查实际响应体，兼容 ResponseEntity<ApiResult<T>>
    return true;
  }

  @Override
  public Object beforeBodyWrite(
      Object body,
      @NonNull MethodParameter returnType,
      @NonNull MediaType selectedContentType,
      @NonNull Class<? extends HttpMessageConverter<?>> selectedConverterType,
      @NonNull ServerHttpRequest request,
      @NonNull ServerHttpResponse response) {

    if (!(body instanceof ApiResult<?> result)) {
      return body;
    }

    // 已经有 traceId 时不覆盖
    if (result.traceId() != null && !result.traceId().isBlank()) {
      return result;
    }

    String traceId = traceIdProvider.currentTraceId();

    if (traceId == null || traceId.isBlank()) {
      return result;
    }

    return result.withTraceId(traceId);
  }
}
