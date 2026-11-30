package com.alpha.gateway.config;

import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.reactor.filter.SaReactorFilter;
import cn.dev33.satoken.router.SaRouter;
import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.util.SaResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import java.util.Map;

/**
 * 网关轻量化鉴权定位：
 * 1. 边界剥离客户端伪造的 X-Channel，按域名/部署模式注入可信渠道标识；
 * 2. 统一登录校验（SaReactorFilter）与粗粒度路由拦截；
 * 3. 细粒度权限、水平越权(@CheckPlanScope)和防重放下沉各业务服务。
 */
@Configuration
public class GatewayAuthConfiguration {

  private final Map<String, StpLogic> logics = Map.of(
      "INTERNET", new StpLogic("internet"),
      "HQ", new StpLogic("hq"),
      "BRANCH", new StpLogic("branch")
  );

  @Bean
  @Order(-100)
  public SaReactorFilter saReactorFilter(
      @Value("${alpha.gateway.default-channel:HQ}") String defaultChannel) {
    return new SaReactorFilter()
        .addInclude("/**")
        .addExclude("/api/v1/auth/login", "/actuator/**")
        .setAuth(obj -> SaRouter.match("/**", r -> {
          String ch = SaHolder.getRequest().getHeader("X-Edge-Channel");
          String channel = (ch != null && logics.containsKey(ch)) ? ch : defaultChannel;
          logics.get(channel).checkLogin();
        }))
        .setError(e -> SaResult.error("网关认证失败: " + e.getMessage()).setCode(401));
  }

  @Bean
  @Order(Ordered.HIGHEST_PRECEDENCE)
  public GlobalFilter trustedChannelEdgeFilter(
      @Value("${alpha.gateway.default-channel:HQ}") String defaultChannel) {
    return (exchange, chain) -> {
      String host = exchange.getRequest().getHeaders().getFirst("Host");
      String trustedChannel = (host != null && host.contains("branch")) ? "BRANCH" : defaultChannel;
      var mutatedReq = exchange.getRequest().mutate()
          .headers(h -> {
            h.remove("X-Channel");
            h.set("X-Channel", trustedChannel);
          })
          .build();
      return chain.filter(exchange.mutate().request(mutatedReq).build());
    };
  }
}
