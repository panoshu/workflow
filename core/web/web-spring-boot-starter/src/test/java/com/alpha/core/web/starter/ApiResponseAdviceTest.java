package com.alpha.core.web.starter;

import com.alpha.core.web.api.ApiResult;
import com.alpha.core.web.api.TraceIdProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * ApiResponseAdvice：非 ApiResult 透传、已有 traceId 不覆盖、缺失时自动补齐。
 */
class ApiResponseAdviceTest {

  private static final Class<? extends HttpMessageConverter<?>> CONVERTER_TYPE =
      StringHttpMessageConverter.class;
  private final TraceIdProvider provider = () -> "trace-from-agent";
  private final ApiResponseAdvice advice = new ApiResponseAdvice(provider);
  private final ServerHttpRequest request = mock(ServerHttpRequest.class);
  private final ServerHttpResponse response = mock(ServerHttpResponse.class);
  private MethodParameter returnType;

  public static ApiResult<String> sampleReturn() {
    return null;
  }

  @BeforeEach
  void setUp() throws NoSuchMethodException {
    returnType = new MethodParameter(getClass().getDeclaredMethod("sampleReturn"), -1);
  }

  private Object write(Object body) {
    return advice.beforeBodyWrite(body, returnType, MediaType.APPLICATION_JSON,
        CONVERTER_TYPE, request, response);
  }

  @Test
  void supportsEverythingForUnifiedInspection() {
    assertThat(advice.supports(returnType, CONVERTER_TYPE)).isTrue();
  }

  @Test
  void nonApiResultBodiesPassThrough() {
    assertThat(write("raw body")).isEqualTo("raw body");
    assertThat(write(null)).isNull();
  }

  @Test
  void existingTraceIdIsPreserved() {
    Object out = write(ApiResult.success("d", "already-set"));
    assertThat(out).isInstanceOf(ApiResult.class);
    assertThat(((ApiResult<?>) out).traceId()).isEqualTo("already-set");
  }

  @Test
  void missingTraceIdIsFilledFromProvider() {
    Object out = write(ApiResult.success("d"));
    assertThat(out).isInstanceOf(ApiResult.class);
    assertThat(((ApiResult<?>) out).traceId()).isEqualTo("trace-from-agent");
  }

  @Test
  void blankOrNullProviderTraceIdLeavesResultUntouched() {
    ApiResponseAdvice blankProvider = new ApiResponseAdvice(() -> "  ");
    Object blank = blankProvider.beforeBodyWrite(ApiResult.success("d"), returnType,
        MediaType.APPLICATION_JSON, CONVERTER_TYPE, request, response);
    assertThat(((ApiResult<?>) blank).traceId()).isNull();

    ApiResponseAdvice nullProvider = new ApiResponseAdvice(() -> null);
    Object absent = nullProvider.beforeBodyWrite(ApiResult.success("d"), returnType,
        MediaType.APPLICATION_JSON, CONVERTER_TYPE, request, response);
    assertThat(((ApiResult<?>) absent).traceId()).isNull();
  }
}
