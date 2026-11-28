package com.alpha.core.observability.starter.autoconfigure;

import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.starter.OtelBusinessIdContext;
import com.alpha.core.observability.starter.async.OtelContextTaskDecorator;
import com.alpha.core.observability.starter.web.BusinessIdHeaderResolver;
import com.alpha.core.observability.starter.web.BusinessIdIngressInterceptor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.core.task.TaskDecorator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

@DisplayName("ObservabilityAutoConfiguration 自动装配条件测试")
class ObservabilityAutoConfigurationTest {

  private final WebApplicationContextRunner webContextRunner =
      new WebApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(ObservabilityAutoConfiguration.class));

  private final ApplicationContextRunner nonWebContextRunner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(ObservabilityAutoConfiguration.class));

  @Test
  @DisplayName("Servlet Web 环境下应自动装配全部核心 Bean 与 MVC 拦截器")
  void shouldAutoConfigureAllBeansInServletWebApplication() {
    webContextRunner.run(
        context -> {
          assertThat(context).hasSingleBean(BusinessIdContext.class);
          assertThat(context.getBean(BusinessIdContext.class))
              .isInstanceOf(OtelBusinessIdContext.class);
          assertThat(context).hasSingleBean(TaskDecorator.class);
          assertThat(context.getBean(TaskDecorator.class))
              .isInstanceOf(OtelContextTaskDecorator.class);
          assertThat(context).hasSingleBean(BusinessIdHeaderResolver.class);
          assertThat(context).hasSingleBean(BusinessIdIngressInterceptor.class);
        });
  }

  @Test
  @DisplayName("非 Web 环境（如纯 MQ 消费者/定时任务服务）应只装配核心上下文与异步装饰器，不注册 Web 组件")
  void shouldOnlyConfigureCoreAndAsyncBeansInNonWebApplication() {
    nonWebContextRunner.run(
        context -> {
          assertThat(context).hasSingleBean(BusinessIdContext.class);
          assertThat(context).hasSingleBean(TaskDecorator.class);
          assertThat(context).doesNotHaveBean(BusinessIdHeaderResolver.class);
          assertThat(context).doesNotHaveBean(BusinessIdIngressInterceptor.class);
        });
  }

  @Test
  @DisplayName("配置 alpha.observability.business-id.enabled=false 时应关闭所有自动装配")
  void shouldBackOffWhenDisabledByProperty() {
    webContextRunner
        .withPropertyValues("alpha.observability.business-id.enabled=false")
        .run(
            context -> {
              assertThat(context).doesNotHaveBean(BusinessIdContext.class);
              assertThat(context).doesNotHaveBean(TaskDecorator.class);
              assertThat(context).doesNotHaveBean(BusinessIdIngressInterceptor.class);
            });
  }

  @Test
  @DisplayName("当业务服务自定义了 BusinessIdContext Bean 时，自动配置应退让")
  void shouldBackOffWhenCustomBusinessIdContextProvided() {
    BusinessIdContext customContext = mock(BusinessIdContext.class);
    webContextRunner
        .withBean(BusinessIdContext.class, () -> customContext)
        .run(
            context -> {
              assertThat(context).hasSingleBean(BusinessIdContext.class);
              assertThat(context.getBean(BusinessIdContext.class)).isSameAs(customContext);
            });
  }
}
