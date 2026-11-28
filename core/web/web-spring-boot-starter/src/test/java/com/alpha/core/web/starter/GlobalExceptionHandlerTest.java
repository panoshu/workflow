package com.alpha.core.web.starter;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.SystemException;
import com.alpha.core.exception.ValueValidationException;
import com.alpha.core.web.api.ApiResult;
import com.alpha.core.web.api.WebError;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * GlobalExceptionHandler 完整契约测试：
 * 1. 直接方法调用：验证业务异常、系统异常、兜底防线与直接抛出的 ValueValidationException；
 * 2. Standalone MockMvc：验证真实 HTTP 链路下的 Bean Validation、纯 Java Record 构造器校验与嵌套路径提取。
 */
class GlobalExceptionHandlerTest {

  private GlobalExceptionHandler handler;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    handler = new GlobalExceptionHandler();
    mockMvc = MockMvcBuilders
        .standaloneSetup(new DummyTestController())
        .setControllerAdvice(handler)
        .build();
  }

  // ======================================================================
  // 一、直接方法调用测试（业务 / 系统 / 兜底防线）
  // ======================================================================

  @Validated
  @RestController
  @RequestMapping("/test")
  static class DummyTestController {

    @PostMapping("/orders")
    public ApiResult<String> createOrder(@RequestBody @Valid DummyOrderRequest req) {
      return ApiResult.success("ok");
    }

    @GetMapping("/direct-value-error")
    public ApiResult<Void> directValueError() {
      throw new ValueValidationException("dateRange", "INVALID_RANGE", "开始日期不能晚于结束日期");
    }
  }

  // ======================================================================
  // 二、真实 HTTP 链路测试（校验明细提取 + Record 紧凑构造器反序列化）
  // ======================================================================

  record DummyOrderRequest(
      @NotBlank(message = "渠道不能为空") String channel,
      @NotBlank @Size(max = 10, message = "客户号长度不能超过10") String customerNo,
      DummyPageQuery pageQuery,
      DummyAmount amount
  ) {
  }

  // ======================================================================
  // 测试专用桩控制器与请求模型
  // ======================================================================

  record DummyPageQuery(int page, int size) {
    DummyPageQuery {
      if (page < 1) {
        throw new ValueValidationException("page", "MIN_VALUE", "页码必须大于等于 1");
      }
    }
  }

  record DummyAmount(@JsonValue int value) {
    @JsonCreator
    DummyAmount {
      if (value <= 0) {
        throw new IllegalArgumentException("金额必须大于0");
      }
    }
  }

  @Nested
  @DisplayName("一、业务、系统与兜底异常处理器测试")
  class DirectHandlerTests {

    private final HttpServletRequest request = mock(HttpServletRequest.class);

    @BeforeEach
    void initRequest() {
      when(request.getRequestURI()).thenReturn("/api/orders");
    }

    private HttpServletResponse responseCommitted(boolean committed) {
      HttpServletResponse response = mock(HttpServletResponse.class);
      when(response.isCommitted()).thenReturn(committed);
      return response;
    }

    @Test
    @DisplayName("业务异常应返回失败信封并保留对外展示明细")
    void businessExceptionReturnsEnvelopeWithDisplayMessage() {
      BusinessException exception =
          new BusinessException(WebError.BAD_REQUEST).withUserDetail("名称已被占用");

      ApiResult<Void> result = handler.handleBizException(exception, request);

      assertThat(result.isSuccess()).isFalse();
      assertThat(result.code()).isEqualTo("WEB.0001");
      assertThat(result.message()).isEqualTo("请求参数错误，名称已被占用");
      assertThat(result.data()).isNull();
      assertThat(result.details()).isEmpty();
    }

    @Test
    @DisplayName("系统异常应脱敏返回标准提示，不泄露内部细节")
    void systemExceptionReturnsSanitisedStandardMessage() {
      SystemException exception =
          new SystemException(WebError.INTERNAL_SERVER_ERROR).withUserDetail("jdbc:mysql://internal/db");

      ApiResult<Void> result = handler.handleSystemException(exception, request);

      assertThat(result.code()).isEqualTo("WEB.0050");
      assertThat(result.message()).isEqualTo("系统开小差了，请稍后再试");
      assertThat(result.message()).doesNotContain("internal");
    }

    @Test
    @DisplayName("未知异常在响应未提交时应返回 500 兜底信封")
    void unknownExceptionProducesInternalErrorEnvelope() {
      ResponseEntity<Object> entity =
          handler.handleUnknownException(new RuntimeException("boom"), request, responseCommitted(false));

      assertThat(entity).isNotNull();
      assertThat(entity.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
      assertThat(entity.getBody()).isInstanceOf(ApiResult.class);
      ApiResult<?> body = (ApiResult<?>) entity.getBody();
      assertThat(body.code()).isEqualTo(WebError.UNKNOWN_ERROR.code());
      assertThat(body.message()).isEqualTo(WebError.UNKNOWN_ERROR.message());
    }

    @Test
    @DisplayName("响应已提交时跳过写入错误体并返回 null")
    void committedResponseSkipsErrorBody() {
      ResponseEntity<Object> entity =
          handler.handleUnknownException(new RuntimeException("late failure"), request, responseCommitted(true));
      assertThat(entity).isNull();
    }

    @Test
    @DisplayName("客户端主动断开连接（Broken pipe）应静默忽略并返回 null")
    void clientDisconnectedExceptionReturnsNull() {
      IOException brokenPipe = new IOException("Broken pipe");
      ResponseEntity<Object> entity =
          handler.handleUnknownException(brokenPipe, request, responseCommitted(false));
      assertThat(entity).isNull();
    }
  }

  @Nested
  @DisplayName("二、HTTP 参数校验与纯 Java Record 自校验测试")
  class HttpValidationTests {

    @Test
    @DisplayName("Bean Validation (@NotBlank / @Size) 校验失败应返回 400 及完整 details 列表")
    void shouldExtractBeanValidationViolations() throws Exception {
      String invalidJson = """
          {
            "channel": "",
            "customerNo": "12345678901"
          }
          """;

      mockMvc.perform(post("/test/orders")
              .contentType(MediaType.APPLICATION_JSON)
              .content(invalidJson))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.isSuccess").value(false))
          .andExpect(jsonPath("$.code").value(WebError.BAD_REQUEST.code()))
          .andExpect(jsonPath("$.details.length()").value(2))
          .andExpect(jsonPath("$.details[?(@.field == 'channel')].message").value("渠道不能为空"))
          .andExpect(jsonPath("$.details[?(@.field == 'customerNo')].message").value("客户号长度不能超过10"));
    }

    @Test
    @DisplayName("嵌套纯 Java Record 紧凑构造器抛出 ValueValidationException 时应拼接完整路径 (pageQuery.page)")
    void shouldExtractNestedRecordValueValidationExceptionWithFullPath() throws Exception {
      String invalidPageJson = """
          {
            "channel": "APP",
            "customerNo": "C001",
            "pageQuery": {
              "page": 0,
              "size": 20
            }
          }
          """;

      mockMvc.perform(post("/test/orders")
              .contentType(MediaType.APPLICATION_JSON)
              .content(invalidPageJson))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.isSuccess").value(false))
          .andExpect(jsonPath("$.message").value("pageQuery.page 页码必须大于等于 1"))
          .andExpect(jsonPath("$.details.length()").value(1))
          .andExpect(jsonPath("$.details[0].field").value("pageQuery.page"))
          .andExpect(jsonPath("$.details[0].code").value("MIN_VALUE"))
          .andExpect(jsonPath("$.details[0].message").value("页码必须大于等于 1"));
    }

    @Test
    @DisplayName("纯 Java Record 紧凑构造器抛出普通 IllegalArgumentException 时应安全兜底为 INVALID_ARGUMENT")
    void shouldFallbackWhenRecordThrowsPlainIllegalArgumentException() throws Exception {
      String invalidAmountJson = """
          {
            "channel": "APP",
            "customerNo": "C001",
            "amount": -100
          }
          """;

      mockMvc.perform(post("/test/orders")
              .contentType(MediaType.APPLICATION_JSON)
              .content(invalidAmountJson))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.details[0].field").value("amount"))
          .andExpect(jsonPath("$.details[0].code").value("INVALID_ARGUMENT"))
          .andExpect(jsonPath("$.details[0].message").value("金额必须大于0"));
    }

    @Test
    @DisplayName("业务方法中直接抛出 ValueValidationException 应返回 400 及结构化 details")
    void shouldHandleDirectValueValidationException() throws Exception {
      mockMvc.perform(get("/test/direct-value-error"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.details[0].field").value("dateRange"))
          .andExpect(jsonPath("$.details[0].code").value("INVALID_RANGE"))
          .andExpect(jsonPath("$.details[0].message").value("开始日期不能晚于结束日期"));
    }

    @Test
    @DisplayName("不支持的 HTTP Method (405) 应由父类路由并统一改写为 ApiResult JSON")
    void shouldRewriteStandardSpringMvc405ToApiResult() throws Exception {
      mockMvc.perform(get("/test/orders"))
          .andExpect(status().isMethodNotAllowed())
          .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
          .andExpect(jsonPath("$.isSuccess").value(false))
          .andExpect(jsonPath("$.code").value(WebError.METHOD_NOT_ALLOWED.code()));
    }
  }
}
