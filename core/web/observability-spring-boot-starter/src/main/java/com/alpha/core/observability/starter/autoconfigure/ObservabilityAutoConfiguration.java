package com.alpha.core.observability.starter.autoconfigure;

import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.starter.OtelBusinessIdContext;
import com.alpha.core.observability.starter.async.OtelContextTaskDecorator;
import com.alpha.core.observability.starter.web.BusinessIdHeaderResolver;
import com.alpha.core.observability.starter.web.BusinessIdIngressInterceptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.task.TaskDecorator;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@AutoConfiguration
@EnableConfigurationProperties(ObservabilityProperties.class)
@ConditionalOnProperty(
    prefix = "alpha.observability.business-id",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
public class ObservabilityAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean(BusinessIdContext.class)
  public BusinessIdContext businessIdContext(ObservabilityProperties properties) {
    return new OtelBusinessIdContext(
        properties.headerName(), properties.writeResponseHeader());
  }

  /**
   * 注册全局 TaskDecorator Bean：Spring Boot 的 TaskExecutionAutoConfiguration 会自动将其装配到 @Async 默认线程池中。
   */
  @Bean
  @ConditionalOnMissingBean(TaskDecorator.class)
  public TaskDecorator otelContextTaskDecorator() {
    return new OtelContextTaskDecorator();
  }

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
  @ConditionalOnClass(WebMvcConfigurer.class)
  static class ServletWebBusinessIdConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public BusinessIdHeaderResolver businessIdHeaderResolver(ObservabilityProperties properties) {
      return new BusinessIdHeaderResolver(properties.headerName());
    }

    @Bean
    @ConditionalOnMissingBean
    public BusinessIdIngressInterceptor businessIdIngressInterceptor(
        BusinessIdContext businessIdContext, BusinessIdHeaderResolver resolver) {
      return new BusinessIdIngressInterceptor(businessIdContext, resolver);
    }

    @Bean
    public WebMvcConfigurer businessIdWebMvcConfigurer(
        ObservabilityProperties properties, BusinessIdIngressInterceptor interceptor) {
      return new WebMvcConfigurer() {
        @Override
        public void addInterceptors(InterceptorRegistry registry) {
          var registration =
              registry
                  .addInterceptor(interceptor)
                  .order(Ordered.HIGHEST_PRECEDENCE + 10);

          if (!properties.includePatterns().isEmpty()) {
            registration.addPathPatterns(properties.includePatterns());
          }
          if (!properties.excludePatterns().isEmpty()) {
            registration.excludePathPatterns(properties.excludePatterns());
          }
        }
      };
    }
  }
}
