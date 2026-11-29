package com.alpha.core.observability.starter.autoconfigure;

import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.starter.OtelBusinessIdContext;
import com.alpha.core.observability.starter.aop.BusinessIdAspect;
import com.alpha.core.observability.starter.async.OtelContextTaskDecorator;
import com.alpha.core.observability.starter.web.BusinessIdClientHttpRequestInterceptor;
import com.alpha.core.observability.starter.web.BusinessIdHeaderResolver;
import com.alpha.core.observability.starter.web.BusinessIdServletFilter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.boot.web.client.RestTemplateCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.http.client.ClientHttpRequestInterceptor;

import java.util.EnumSet;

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

  /**
   * 声明式 @WithBusinessId 切面自动装配（仅在引入了 AspectJ / spring-boot-starter-aop 时生效）。
   */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(Aspect.class)
  static class AopBusinessIdConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public BusinessIdAspect businessIdAspect(BusinessIdContext businessIdContext) {
      return new BusinessIdAspect(businessIdContext);
    }
  }

  /**
   * RestClient / RestTemplate 出站业务 ID 自动传播装配。
   */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(ClientHttpRequestInterceptor.class)
  static class HttpClientBusinessIdConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public BusinessIdClientHttpRequestInterceptor businessIdClientHttpRequestInterceptor(
        BusinessIdContext businessIdContext, ObservabilityProperties properties) {
      return new BusinessIdClientHttpRequestInterceptor(
          businessIdContext, properties.headerName());
    }

    @Bean
    @ConditionalOnClass(RestClientCustomizer.class)
    public RestClientCustomizer businessIdRestClientCustomizer(
        BusinessIdClientHttpRequestInterceptor interceptor) {
      return restClientBuilder -> restClientBuilder.requestInterceptor(interceptor);
    }

    @Bean
    @ConditionalOnClass(RestTemplateCustomizer.class)
    public RestTemplateCustomizer businessIdRestTemplateCustomizer(
        BusinessIdClientHttpRequestInterceptor interceptor) {
      return restTemplate -> restTemplate.getInterceptors().add(interceptor);
    }
  }

  /**
   * Servlet Web 入站过滤器装配（替代原 HandlerInterceptor，完整包裹 GlobalExceptionHandler 异常阶段）。
   */
  @Configuration(proxyBeanMethods = false)
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
  @ConditionalOnClass(Filter.class)
  static class ServletWebBusinessIdConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public BusinessIdHeaderResolver businessIdHeaderResolver(ObservabilityProperties properties) {
      return new BusinessIdHeaderResolver(properties.headerName());
    }

    @Bean
    @ConditionalOnMissingBean
    public BusinessIdServletFilter businessIdServletFilter(
        BusinessIdContext businessIdContext,
        BusinessIdHeaderResolver headerResolver,
        ObservabilityProperties properties) {
      return new BusinessIdServletFilter(
          businessIdContext,
          headerResolver,
          properties.includePatterns(),
          properties.excludePatterns(),
          properties.headerName(),
          properties.writeResponseHeader());
    }

    @Bean
    public FilterRegistrationBean<BusinessIdServletFilter> businessIdFilterRegistration(
        BusinessIdServletFilter filter) {
      FilterRegistrationBean<BusinessIdServletFilter> registration =
          new FilterRegistrationBean<>(filter);
      registration.addUrlPatterns("/*");
      registration.setDispatcherTypes(EnumSet.of(DispatcherType.REQUEST, DispatcherType.ASYNC));
      // RequestContextFilter 默认 order 为 -105，设为 -50 确保 RequestContextHolder 已初始化，
      // 同时仍早于 Spring Security (0) 与 DispatcherServlet 执行
      registration.setOrder(-50);
      return registration;
    }
  }
}
