package com.alpha.gateway.config;

import cn.dev33.satoken.config.SaTokenConfig;
import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.reactor.filter.SaReactorFilter;
import cn.dev33.satoken.router.SaRouter;
import cn.dev33.satoken.stp.StpLogic;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.web.api.ApiResult;
import com.alpha.core.web.api.WebError;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;

import java.util.EnumMap;
import java.util.Map;

@Configuration
public class GatewayAuthConfiguration {

  private final Map<ChannelType, StpLogic> logics = buildChannelLogics();

  private static Map<ChannelType, StpLogic> buildChannelLogics() {
    Map<ChannelType, StpLogic> map = new EnumMap<>(ChannelType.class);
    for (ChannelType channel : ChannelType.values()) {
      StpLogic logic = new StpLogic(channel.name().toLowerCase());
      SaTokenConfig cfg = new SaTokenConfig();
      cfg.setTokenName(channel.tokenHeader());
      cfg.setIsReadCookie(false);
      cfg.setIsReadHeader(true);
      cfg.setTokenStyle("simple-uuid");
      logic.setConfig(cfg);
      map.put(channel, logic);
    }
    return map;
  }

  @Bean
  @Order(-100)
  public SaReactorFilter saReactorFilter(
      @Value("${alpha.gateway.default-channel:HQ}") String defaultChannel,
      ObjectMapper objectMapper) {
    ChannelType fallback = parseChannel(defaultChannel, ChannelType.HQ);
    return new SaReactorFilter()
        .addInclude("/**")
        .addExclude("/api/v1/auth/login", "/api/v1/auth/login/resume", "/api/v1/auth/challenges/**", "/api/v1/auth/qr/**", "/public/v1/files/**", "/actuator/**")
        .setAuth(obj -> {
          if ("OPTIONS".equalsIgnoreCase(SaHolder.getRequest().getMethod())) {
            return;
          }
          SaRouter.match("/**", r -> {
            ChannelType channel = resolveChannelFromSaHolder(fallback);
            logics.get(channel).checkLogin();
          });
        })
        .setError(e -> {
          if (SaHolder.getResponse().getSource() instanceof ServerHttpResponse resp) {
            resp.setStatusCode(HttpStatusCode.valueOf(401));
            resp.getHeaders().setContentType(MediaType.APPLICATION_JSON);
          }
          return toJson(objectMapper, ApiResult.failure(WebError.UNAUTHORIZED, "网关认证失败: " + e.getMessage()));
        });
  }

  @Bean
  @Order(Ordered.HIGHEST_PRECEDENCE)
  public GlobalFilter trustedChannelEdgeFilter(
      @Value("${alpha.gateway.default-channel:HQ}") String defaultChannel) {
    ChannelType fallback = parseChannel(defaultChannel, ChannelType.HQ);
    return (exchange, chain) -> {
      ChannelType trustedChannel = resolveChannelFromHeaders(exchange.getRequest().getHeaders(), fallback);
      var mutatedReq = exchange.getRequest().mutate()
          .headers(h -> h.set("X-Channel", trustedChannel.name()))
          .build();
      return chain.filter(exchange.mutate().request(mutatedReq).build());
    };
  }

  private static ChannelType resolveChannelFromSaHolder(ChannelType fallback) {
    String ch = SaHolder.getRequest().getHeader("X-Channel");
    ChannelType parsed = parseChannel(ch, null);
    if (parsed != null) {
      return parsed;
    }
    for (ChannelType ct : ChannelType.values()) {
      String tk = SaHolder.getRequest().getHeader(ct.tokenHeader());
      if (tk != null && !tk.isBlank()) {
        return ct;
      }
    }
    return fallback;
  }

  private static ChannelType resolveChannelFromHeaders(HttpHeaders headers, ChannelType fallback) {
    ChannelType parsed = parseChannel(headers.getFirst("X-Channel"), null);
    if (parsed != null) {
      return parsed;
    }
    for (ChannelType ct : ChannelType.values()) {
      String tk = headers.getFirst(ct.tokenHeader());
      if (tk != null && !tk.isBlank()) {
        return ct;
      }
    }
    return fallback;
  }

  private static ChannelType parseChannel(String raw, ChannelType fallback) {
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    try {
      return ChannelType.valueOf(raw.trim().toUpperCase());
    } catch (IllegalArgumentException ignored) {
      return fallback;
    }
  }

  private static String toJson(ObjectMapper objectMapper, ApiResult<?> result) {
    try {
      return objectMapper.writeValueAsString(result);
    } catch (JsonProcessingException e) {
      return "{\"isSuccess\":false,\"code\":\"WEB.0002\",\"message\":\"网关认证失败\",\"data\":null,\"details\":[]}";
    }
  }
}
