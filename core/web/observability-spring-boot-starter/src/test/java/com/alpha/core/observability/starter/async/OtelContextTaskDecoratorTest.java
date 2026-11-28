package com.alpha.core.observability.starter.async;

import com.alpha.core.observability.api.BusinessIdValidator;
import com.alpha.core.observability.starter.OtelBusinessIdContext;
import io.opentelemetry.api.baggage.Baggage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("OtelContextTaskDecorator 真实线程池上下文传播与复用隔离测试")
class OtelContextTaskDecoratorTest {

  private OtelBusinessIdContext context;
  private ThreadPoolTaskExecutor executor;

  @BeforeEach
  void setUp() {
    MDC.clear();
    context = new OtelBusinessIdContext(BusinessIdValidator.HEADER_NAME, false);
    // 使用单线程线程池，强制验证同一工作线程在连续执行多个任务时的复用隔离能力
    executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(1);
    executor.setMaxPoolSize(1);
    executor.setQueueCapacity(10);
    executor.setThreadNamePrefix("test-pool-");
    executor.setTaskDecorator(new OtelContextTaskDecorator());
    executor.initialize();
  }

  @AfterEach
  void tearDown() {
    executor.shutdown();
    MDC.clear();
  }

  @Test
  @DisplayName("提交异步任务时应完整传播 OTel Baggage 与 MDC，且线程池复用执行下一无上下文任务时绝不串扰")
  void shouldPropagateContextAndCleanUpForPooledThreadReuse() throws Exception {
    // 1. 主线程绑定 BusinessId = A 并提交异步任务
    CompletableFuture<String> taskWithContext = new CompletableFuture<>();
    context.runWith(
        "BIZ-ASYNC-A",
        () -> {
          MDC.put("extraKey", "extraVal");
          try {
            executor.execute(
                () -> {
                  String otelBiz =
                      Baggage.current().getEntryValue(BusinessIdValidator.BAGGAGE_KEY);
                  String mdcBiz = MDC.get(BusinessIdValidator.MDC_KEY);
                  String extra = MDC.get("extraKey");
                  taskWithContext.complete(otelBiz + "|" + mdcBiz + "|" + extra);
                });
          } finally {
            MDC.remove("extraKey");
          }
        });

    assertThat(taskWithContext.get(5, TimeUnit.SECONDS))
        .isEqualTo("BIZ-ASYNC-A|BIZ-ASYNC-A|extraVal");

    // 2. 主线程在无任何上下文的情况下，向同一个单线程线程池提交第二个任务
    CompletableFuture<String> taskWithoutContext = new CompletableFuture<>();
    executor.execute(
        () -> {
          String otelBiz = Baggage.current().getEntryValue(BusinessIdValidator.BAGGAGE_KEY);
          String mdcBiz = MDC.get(BusinessIdValidator.MDC_KEY);
          String extra = MDC.get("extraKey");
          taskWithoutContext.complete(otelBiz + "|" + mdcBiz + "|" + extra);
        });

    // 必须全部为 null，绝不能残留上一任务的 BIZ-ASYNC-A
    assertThat(taskWithoutContext.get(5, TimeUnit.SECONDS)).isEqualTo("null|null|null");
  }
}
