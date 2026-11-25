package com.alpha.core.web;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.SystemException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** GlobalExceptionHandler 的对外契约：业务 200 包体、系统异常脱敏、兜底 500。 */
class GlobalExceptionHandlerTest {

  private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
  private final HttpServletRequest request = mock(HttpServletRequest.class);

  @BeforeEach
  void setUp() {
    when(request.getRequestURI()).thenReturn("/api/orders");
  }

  private HttpServletResponse responseCommitted(boolean committed) {
    HttpServletResponse response = mock(HttpServletResponse.class);
    when(response.isCommitted()).thenReturn(committed);
    return response;
  }

  @Test
  void businessExceptionReturnsEnvelopeWithDisplayMessage() {
    BusinessException exception =
        new BusinessException(WebError.BAD_REQUEST).withUserDetail("名称已被占用");

    ApiResult<Void> result = handler.handleBizException(exception, request);

    assertThat(result.isSuccess()).isFalse();
    assertThat(result.code()).isEqualTo("WEB.0001");
    assertThat(result.message()).isEqualTo("请求参数错误，名称已被占用");
    assertThat(result.data()).isNull();
  }

  @Test
  void systemExceptionReturnsSanitisedStandardMessage() {
    SystemException exception =
        new SystemException(WebError.INTERNAL_SERVER_ERROR).withUserDetail("jdbc:mysql://internal/db");

    ApiResult<Void> result = handler.handleSystemException(exception, request);

    assertThat(result.code()).isEqualTo("WEB.0050");
    assertThat(result.message()).isEqualTo("系统开小差了，请稍后再试");
    assertThat(result.message()).doesNotContain("internal");
  }

  @Test
  void unknownExceptionProducesInternalErrorEnvelope() {
    ResponseEntity<Object> entity =
        handler.handleUnknownException(new RuntimeException("boom"), request, responseCommitted(false));

    assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(entity.getBody()).isInstanceOf(ApiResult.class);
    ApiResult<?> body = (ApiResult<?>) entity.getBody();
    assertThat(body.code()).isEqualTo(WebError.UNKNOWN_ERROR.code());
    assertThat(body.message()).isEqualTo(WebError.UNKNOWN_ERROR.message());
  }

  @Test
  void committedResponseSkipsErrorBody() {
    ResponseEntity<Object> entity =
        handler.handleUnknownException(new RuntimeException("late failure"), request, responseCommitted(true));
    assertThat(entity).isNull();
  }
}
