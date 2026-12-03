package com.alpha.gateway.config;

import cn.dev33.satoken.config.SaTokenConfig;
import cn.dev33.satoken.exception.SaTokenException;
import cn.dev33.satoken.reactor.context.SaReactorSyncHolder;
import cn.dev33.satoken.stp.StpLogic;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.web.api.ApiResult;
import com.alpha.core.web.api.WebError;
import com.alpha.gateway.crypto.GatewayCryptoProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 网关三渠道认证、防伪造身份头清洗与单次 Redis 鉴权透传配置。
 */
@Configuration
@EnableConfigurationProperties(GatewayCryptoProperties.class)
public class GatewayAuthConfiguration {

  private static final List<String> AUTH_EXCLUDE_PATHS = List.of(
      "/api/v1/auth/login",
      "/api/v1/auth/login/resume",
      "/api/v1/auth/challenges/**",
      "/api/v1/auth/qr/**",
      "/api/v1/system/verify-codes/send",
      "/public/v1/crypto/**",
      "/public/v1/captcha/**",
      "/public/v1/files/**",
      "/actuator/**");

  private final Map<ChannelType, StpLogic> logics = buildChannelLogics();
  private final AntPathMatcher pathMatcher = new AntPathMatcher();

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

  private static Mono<Void> writeUnauthorized(
      ServerWebExchange exchange, ObjectMapper objectMapper, String msg) {
    ServerHttpResponse resp = exchange.getResponse();
    resp.setStatusCode(HttpStatus.UNAUTHORIZED);
    resp.getHeaders().setContentType(MediaType.APPLICATION_JSON);
    byte[] bytes;
    try {
      bytes = objectMapper.writeValueAsBytes(ApiResult.failure(WebError.UNAUTHORIZED, msg));
    } catch (JsonProcessingException e) {
      bytes = "{\"isSuccess\":false,\"code\":\"WEB.0002\",\"message\":\"网关认证失败\",\"data\":null,\"details\":[]}"
          .getBytes(StandardCharsets.UTF_8);
    }
    return resp.writeWith(Mono.just(resp.bufferFactory().wrap(bytes)));
  }

  private static ChannelType resolveChannelFromHeaders(HttpHeaders headers, ChannelType fallback) {
    String host = headers.getFirst(HttpHeaders.HOST);
    if (host != null) {
      String lower = host.toLowerCase();
      if (lower.startsWith("branch.") || lower.contains(".branch.")) {
        return ChannelType.BRANCH;
      }
      if (lower.startsWith("hq.") || lower.contains(".hq.")) {
        return ChannelType.HQ;
      }
      if (lower.startsWith("net.") || lower.contains("internet")) {
        return ChannelType.INTERNET;
      }
    }
    ChannelType parsed = parseChannel(headers.getFirst("X-Channel"), null);
    if (parsed != null) return parsed;
    for (ChannelType ct : ChannelType.values()) {
      String tk = headers.getFirst(ct.tokenHeader());
      if (tk != null && !tk.isBlank()) return ct;
    }
    return fallback;
  }

  private static Set<ChannelType> parseAllowedChannels(String raw) {
    return Arrays.stream(raw.split(","))
        .map(s -> parseChannel(s, null))
        .filter(java.util.Objects::nonNull)
        .collect(Collectors.toSet());
  }

  private static ChannelType parseChannel(String raw, ChannelType fallback) {
    if (raw == null || raw.isBlank()) return fallback;
    try {
      return ChannelType.valueOf(raw.trim().toUpperCase());
    } catch (IllegalArgumentException ignored) {
      return fallback;
    }
  }

  @Bean
  @Order(Ordered.HIGHEST_PRECEDENCE)
  public WebFilter gatewayAuthAndEdgeFilter(
      @Value("${alpha.gateway.default-channel:HQ}") String defaultChannel,
      @Value("${alpha.gateway.allowed-channels:INTERNET,HQ,BRANCH}") String allowedChannelsRaw,
      ObjectMapper objectMapper) {
    ChannelType fallback = parseChannel(defaultChannel, ChannelType.HQ);
    Set<ChannelType> allowedChannels = parseAllowedChannels(allowedChannelsRaw);

    return (exchange, chain) -> {
      if (HttpMethod.OPTIONS.equals(exchange.getRequest().getMethod())) {
        return chain.filter(exchange);
      }

      HttpHeaders inHeaders = exchange.getRequest().getHeaders();
      ChannelType trustedChannel = resolveChannelFromHeaders(inHeaders, fallback);
      String path = exchange.getRequest().getURI().getPath();
      boolean excluded = isExcluded(path);

      String loginId = null;
      if (!excluded) {
        if (!allowedChannels.contains(trustedChannel)) {
          return writeUnauthorized(exchange, objectMapper, "当前网关实例拒绝该渠道访问: " + trustedChannel);
        }
        try {
          SaReactorSyncHolder.setContext(exchange);
          StpLogic logic = logics.get(trustedChannel);
          logic.checkLogin();
          Object rawId = logic.getLoginId();
          loginId = rawId != null ? String.valueOf(rawId) : null;
        } catch (SaTokenException ex) {
          return writeUnauthorized(exchange, objectMapper, "网关认证失败: " + ex.getMessage());
        } finally {
          SaReactorSyncHolder.clearContext();
        }
      }

      final String resolvedLoginId = loginId;
      var mutatedReq = exchange.getRequest().mutate()
          .headers(h -> {
            h.remove("X-User-Id");
            h.remove("X-Operator-Id");
            h.remove("X-Customer-Code");
            h.remove("X-Active-Plan");
            h.remove("X-Operation-Mode");
            h.set("X-Channel", trustedChannel.name());
            if (resolvedLoginId != null) {
              h.set("X-User-Id", resolvedLoginId);
              h.set("X-Operator-Id", resolvedLoginId);
            }
          })
          .build();
      return chain.filter(exchange.mutate().request(mutatedReq).build());
    };
  }

  private boolean isExcluded(String path) {
    for (String pattern : AUTH_EXCLUDE_PATHS) {
      if (pathMatcher.match(pattern, path)) {
        return true;
      }
    }
    return false;
  }
}
