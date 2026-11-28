package com.alpha.core.observability.starter;

import com.alpha.core.observability.api.BusinessIdValidator;
import io.opentelemetry.api.baggage.Baggage;
import org.junit.jupiter.api.*;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("OtelBusinessIdContext 核心作用域与并发隔离测试")
class OtelBusinessIdContextTest {

  private OtelBusinessIdContext context;

  @BeforeEach
  void setUp() {
    MDC.clear();
    RequestContextHolder.resetRequestAttributes();
    context = new OtelBusinessIdContext(BusinessIdValidator.HEADER_NAME, true);
  }

  @AfterEach
  void tearDown() {
    MDC.clear();
    RequestContextHolder.resetRequestAttributes();
  }

  @Nested
  @DisplayName("基础作用域与异常恢复")
  class BasicScopeTests {

    @Test
    @DisplayName("未建立上下文时 current() 应返回 Optional.empty()")
    void shouldReturnEmptyWhenNoContext() {
      assertThat(context.current()).isEmpty();
      assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isNull();
    }

    @Test
    @DisplayName("callWith 期间应同步绑定 OTel Baggage 与 MDC，正常返回后彻底清理")
    void shouldBindAndRestoreOnCallWithSuccess() {
      String result =
          context.callWith(
              "BAT2026112801",
              () -> {
                assertThat(context.current()).contains("BAT2026112801");
                assertThat(Baggage.current().getEntryValue(BusinessIdValidator.BAGGAGE_KEY))
                    .isEqualTo("BAT2026112801");
                assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isEqualTo("BAT2026112801");
                return "OK";
              });

      assertThat(result).isEqualTo("OK");
      assertThat(context.current()).isEmpty();
      assertThat(Baggage.current().getEntryValue(BusinessIdValidator.BAGGAGE_KEY)).isNull();
      assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isNull();
    }

    @Test
    @DisplayName("runWith 内部抛出异常时也必须精确清理上下文，防止线程残留")
    void shouldRestoreContextWhenActionThrowsException() {
      assertThatThrownBy(
          () ->
              context.runWith(
                  "APP2026112899",
                  () -> {
                    assertThat(context.current()).contains("APP2026112899");
                    throw new IllegalStateException("模拟业务异常");
                  }))
          .isInstanceOf(IllegalStateException.class)
          .hasMessage("模拟业务异常");

      assertThat(context.current()).isEmpty();
      assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isNull();
    }

    @Test
    @DisplayName("传入非法 businessId 应立即拒绝且不污染当前上下文")
    void shouldRejectInvalidBusinessId() {
      assertThatThrownBy(() -> context.runWith("INVALID ID WITH SPACE", () -> {
      }))
          .isInstanceOf(IllegalArgumentException.class);

      assertThat(context.current()).isEmpty();
    }
  }

  @Nested
  @DisplayName("父子嵌套作用域恢复（如批次号 -> 申请单号）")
  class NestedScopeTests {

    @Test
    @DisplayName("内层切换不同 ID 后退出时，必须精确恢复外层父 ID 的 Baggage 与 MDC")
    void shouldRestoreOuterIdAfterNestedDifferentId() {
      context.runWith(
          "BAT001",
          () -> {
            assertThat(context.current()).contains("BAT001");
            assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isEqualTo("BAT001");

            // 模拟基于批次生成子申请单
            context.runWith(
                "APP999",
                () -> {
                  assertThat(context.current()).contains("APP999");
                  assertThat(Baggage.current().getEntryValue(BusinessIdValidator.BAGGAGE_KEY))
                      .isEqualTo("APP999");
                  assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isEqualTo("APP999");
                });

            // 退出子申请单后，必须自动恢复为父批次号
            assertThat(context.current()).contains("BAT001");
            assertThat(Baggage.current().getEntryValue(BusinessIdValidator.BAGGAGE_KEY))
                .isEqualTo("BAT001");
            assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isEqualTo("BAT001");
          });

      // 最外层退出后完全清空
      assertThat(context.current()).isEmpty();
      assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isNull();
    }

    @Test
    @DisplayName("内层设置相同 ID 退出后，外层仍保持有效，直到最外层退出才清理")
    void shouldPreserveOuterIdAfterNestedSameId() {
      context.runWith(
          "ORD001",
          () -> {
            context.runWith("ORD001", () -> assertThat(context.current()).contains("ORD001"));
            assertThat(context.current()).contains("ORD001");
            assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isEqualTo("ORD001");
          });

      assertThat(context.current()).isEmpty();
      assertThat(MDC.get(BusinessIdValidator.MDC_KEY)).isNull();
    }
  }

  @Nested
  @DisplayName("Servlet HTTP 响应头自动回写")
  class ServletResponseHeaderTests {

    @Test
    @DisplayName("处于 Servlet 请求中且响应未提交时，建立上下文应自动回写 X-Business-Id 响应头")
    void shouldWriteResponseHeaderInServletRequest() {
      MockHttpServletRequest request = new MockHttpServletRequest();
      MockHttpServletResponse response = new MockHttpServletResponse();
      RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));

      context.runWith(
          "BAT001",
          () -> {
            assertThat(response.getHeader(BusinessIdValidator.HEADER_NAME)).isEqualTo("BAT001");
            // 嵌套切换到子申请单号时，响应头应更新为最新的权威申请单号
            context.runWith(
                "APP999",
                () ->
                    assertThat(response.getHeader(BusinessIdValidator.HEADER_NAME))
                        .isEqualTo("APP999"));
          });
    }

    @Test
    @DisplayName("响应已提交时不应再尝试修改响应头")
    void shouldNotModifyHeaderWhenResponseAlreadyCommitted() {
      MockHttpServletRequest request = new MockHttpServletRequest();
      MockHttpServletResponse response = new MockHttpServletResponse();
      response.setCommitted(true);
      RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));

      context.runWith("BAT001", () -> assertThat(context.current()).contains("BAT001"));
      assertThat(response.getHeader(BusinessIdValidator.HEADER_NAME)).isNull();
    }

    @Test
    @DisplayName("关闭 writeResponseHeader 配置后不应写入响应头")
    void shouldNotWriteHeaderWhenDisabled() {
      OtelBusinessIdContext disabledHeaderContext =
          new OtelBusinessIdContext(BusinessIdValidator.HEADER_NAME, false);
      MockHttpServletRequest request = new MockHttpServletRequest();
      MockHttpServletResponse response = new MockHttpServletResponse();
      RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));

      disabledHeaderContext.runWith("BAT001", () -> {
      });
      assertThat(response.getHeader(BusinessIdValidator.HEADER_NAME)).isNull();
    }
  }

  @Nested
  @DisplayName("多线程并发隔离")
  class ConcurrencyTests {

    @Test
    @DisplayName("多条业务线程同时执行不同 BusinessId 互不串扰")
    void shouldIsolateAcrossConcurrentThreads() throws Exception {
      int threadCount = 16;
      CountDownLatch startGate = new CountDownLatch(1);
      try (ExecutorService pool = Executors.newFixedThreadPool(threadCount)) {
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
          final String expectedId = "BIZ-THREAD-" + i;
          tasks.add(
              () -> {
                startGate.await(5, TimeUnit.SECONDS);
                return context.callWith(
                    expectedId,
                    () -> {
                      // 模拟交错执行
                      Thread.yield();
                      boolean otelMatch = context.current().map(expectedId::equals).orElse(false);
                      boolean mdcMatch =
                          expectedId.equals(MDC.get(BusinessIdValidator.MDC_KEY));
                      return otelMatch && mdcMatch;
                    });
              });
        }

        List<Future<Boolean>> futures = new ArrayList<>();
        for (Callable<Boolean> task : tasks) {
          futures.add(pool.submit(task));
        }
        startGate.countDown();

        for (Future<Boolean> future : futures) {
          assertThat(future.get(5, TimeUnit.SECONDS)).isTrue();
        }
      }
    }
  }
}
