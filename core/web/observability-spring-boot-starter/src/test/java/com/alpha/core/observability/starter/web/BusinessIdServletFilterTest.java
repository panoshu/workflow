package com.alpha.core.observability.starter.web;

import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.BusinessIdValidator;
import com.alpha.core.observability.starter.OtelBusinessIdContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

@DisplayName("BusinessIdServletFilter MockMvc 同步/异常/异步生命周期集成测试")
class BusinessIdServletFilterTest {

  private BusinessIdContext businessIdContext;
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    MDC.clear();
    businessIdContext = new OtelBusinessIdContext(BusinessIdValidator.HEADER_NAME, true);
    BusinessIdHeaderResolver resolver =
        new BusinessIdHeaderResolver(BusinessIdValidator.HEADER_NAME);
    BusinessIdServletFilter filter =
        new BusinessIdServletFilter(
            businessIdContext,
            resolver,
            List.of("/api/**"),
            List.of("/api/excluded/**"),
            BusinessIdValidator.HEADER_NAME,
            true);

    mockMvc =
        MockMvcBuilders.standaloneSetup(new DummyController(businessIdContext))
            .setControllerAdvice(new DummyExceptionAdvice())
            .addFilter(filter)
            .build();
  }

  @AfterEach
  void tearDown() {
    MDC.clear();
  }

  @Test
  @DisplayName("1. 前端携带合法 X-Business-Id 时，Controller 与 MDC 应获取该 ID 且请求结束后彻底清理")
  void shouldPropagateIncomingHeaderAndCleanUpAfterCompletion() throws Exception {
    mockMvc
        .perform(get("/api/echo").header(BusinessIdValidator.HEADER_NAME, "BAT2026112801"))
        .andExpect(status().isOk())
        .andExpect(content().string("ctx=BAT2026112801,mdc=BAT2026112801"))
        .andExpect(header().string(BusinessIdValidator.HEADER_NAME, "BAT2026112801"));

    assertThat(businessIdContext.current()).isEmpty();
    assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isNull();
  }

  @Test
  @DisplayName("2. 前端未传 Header，后端创建业务生成权威 ID 后应自动回写响应头并清理线程")
  void shouldWriteResponseHeaderWhenGeneratedByBackend() throws Exception {
    mockMvc
        .perform(post("/api/create"))
        .andExpect(status().isOk())
        .andExpect(content().string("created:APP2026112888"))
        .andExpect(header().string(BusinessIdValidator.HEADER_NAME, "APP2026112888"));

    assertThat(businessIdContext.current()).isEmpty();
    assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isNull();
  }

  @Test
  @DisplayName("3. 请求中途通过 bindToRequest 切换子 ID 后抛出异常，全局异常处理器应保留新 ID 且最终清理")
  void shouldRetainReboundBusinessIdInExceptionHandlerAndCleanUp() throws Exception {
    mockMvc
        .perform(post("/api/rebind-and-boom").header(BusinessIdValidator.HEADER_NAME, "BAT2026112801"))
        .andExpect(status().isInternalServerError())
        .andExpect(content().string("failed:APPLY2026112999"))
        .andExpect(header().string(BusinessIdValidator.HEADER_NAME, "APPLY2026112999"));

    assertThat(businessIdContext.current()).isEmpty();
    assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isNull();
  }

  @Test
  @DisplayName("4. 请求头格式非法时应在 Filter 边界拦截并返回 400 Bad Request")
  void shouldRejectInvalidHeaderWithBadRequest() throws Exception {
    mockMvc
        .perform(get("/api/echo").header(BusinessIdValidator.HEADER_NAME, "BAD ID!@#"))
        .andExpect(status().isBadRequest());

    assertThat(businessIdContext.current()).isEmpty();
    assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isNull();
  }

  @Test
  @DisplayName("5. 命中 excludePatterns 的路径应跳过过滤器解析与绑定")
  void shouldSkipExcludedPath() throws Exception {
    mockMvc
        .perform(get("/api/excluded/health").header(BusinessIdValidator.HEADER_NAME, "BAT2026112801"))
        .andExpect(status().isOk())
        .andExpect(content().string("ctx=none,mdc=null"));

    assertThat(businessIdContext.current()).isEmpty();
    assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isNull();
  }

  @Test
  @DisplayName("6. Servlet Async 异步请求场景下，异步启动释放线程 Scope，重新 dispatch 时重建并最终清理")
  void shouldHandleServletAsyncLifecycleProperly() throws Exception {
    MvcResult mvcResult =
        mockMvc
            .perform(get("/api/async").header(BusinessIdValidator.HEADER_NAME, "ASYNC2026112801"))
            .andExpect(request().asyncStarted())
            .andReturn();

    // 容器线程离开 Filter 时必须已清理 ThreadLocal，不残留 Scope
    assertThat(businessIdContext.current()).isEmpty();
    assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isNull();

    // 执行异步分派完成
    mockMvc
        .perform(asyncDispatch(mvcResult))
        .andExpect(status().isOk())
        .andExpect(content().string("async-done"));

    assertThat(businessIdContext.current()).isEmpty();
    assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isNull();
  }

  @RestController
  static class DummyController {
    private final BusinessIdContext context;

    DummyController(BusinessIdContext context) {
      this.context = context;
    }

    @GetMapping("/api/echo")
    public String echo() {
      return "ctx="
          + context.current().orElse("none")
          + ",mdc="
          + MDC.get(BusinessIdValidator.MDC_KEY);
    }

    @GetMapping("/api/excluded/health")
    public String excludedHealth() {
      return echo();
    }

    @PostMapping("/api/create")
    public String create() {
      return context.callWith("APP2026112888", () -> "created:" + context.current().orElse(""));
    }

    @PostMapping("/api/rebind-and-boom")
    public String rebindAndBoom() {
      context.bindToRequest("APPLY2026112999");
      throw new IllegalStateException("downstream failed after rebind");
    }

    @GetMapping("/api/async")
    public Callable<String> async() {
      return () -> "async-done";
    }
  }

  @RestControllerAdvice
  static class DummyExceptionAdvice {

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<String> handleBadRequest(IllegalArgumentException ex) {
      return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("bad_request");
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<String> handleError(IllegalStateException ex) {
      return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
          .body("failed:" + MDC.get(BusinessIdValidator.MDC_KEY));
    }
  }
}
