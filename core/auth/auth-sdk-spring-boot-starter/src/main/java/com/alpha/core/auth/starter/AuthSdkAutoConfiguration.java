package com.alpha.core.auth.starter;

import cn.dev33.satoken.stp.StpInterface;
import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.cache.api.CacheClient;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.ArrayList;
import java.util.List;

@AutoConfiguration
public class AuthSdkAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  public StpChannelManager stpChannelManager() {
    return new StpChannelManager();
  }

  @Bean
  @ConditionalOnMissingBean(StpInterface.class)
  public StpInterface alphaStpInterface(StpChannelManager channelManager) {
    return new AlphaStpInterface(channelManager);
  }

  @Bean
  @ConditionalOnMissingBean(AuthContextAccessor.class)
  public AuthContextAccessor authContextAccessor(StpChannelManager channelManager) {
    return new SaTokenAuthContextAccessor(channelManager);
  }

  @Bean
  @ConditionalOnMissingBean
  public PlanScopeAspect planScopeAspect(AuthContextAccessor authContextAccessor) {
    return new PlanScopeAspect(authContextAccessor);
  }

  @Bean
  @ConditionalOnMissingBean
  public PermissionAspect permissionAspect(AuthContextAccessor authContextAccessor) {
    return new PermissionAspect(authContextAccessor);
  }

  @Bean
  @ConditionalOnMissingBean
  public ReplayProtectionAspect replayProtectionAspect(ObjectProvider<CacheClient> cacheProvider) {
    return new ReplayProtectionAspect(cacheProvider.getIfAvailable());
  }

  /**
   * 统一多级服务调用认证上下文透传：
   * 任何引入 auth-sdk-spring-boot-starter 的服务通过 RestClient/@HttpExchange 调用下游时，
   * 自动透传 X-Channel、三渠道 Token Header、X-Operator-Id 与 X-User-Id，保证多跳调用身份不断链。
   */
  @Bean
  @ConditionalOnClass(RestClientCustomizer.class)
  @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
  public RestClientCustomizer authContextPropagationRestClientCustomizer() {
    List<String> forwardHeaders = new ArrayList<>();
    forwardHeaders.add("X-Channel");
    forwardHeaders.add("X-Operator-Id");
    forwardHeaders.add("X-User-Id");
    for (ChannelType ct : ChannelType.values()) {
      forwardHeaders.add(ct.tokenHeader());
    }
    return builder -> builder.requestInterceptor((request, body, execution) -> {
      if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
        HttpServletRequest src = attrs.getRequest();
        for (String name : forwardHeaders) {
          String val = src.getHeader(name);
          if (val != null && !val.isBlank() && !request.getHeaders().containsKey(name)) {
            request.getHeaders().set(name, val);
          }
        }
      }
      return execution.execute(request, body);
    });
  }
}
