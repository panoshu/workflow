package com.alpha.gateway.crypto;

import com.alpha.core.web.api.ApiResult;
import com.alpha.core.web.api.WebError;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 互联网网关国密全报文加解密 + SM3 摘要校验过滤器（高性能优化版）：
 * 1. 路径规则匹配结果使用有界缓存（最多 2048 条），消除每次请求的 AntPathMatcher 重复匹配开销；
 * 2. 请求/响应体缓存设置 2MB 安全上限，并自动跳过 SSE 与文件下载流；
 * 3. 使用 DataBufferUtils.join 聚合后立即 release 释放堆外内存，通过 ServerHttpRequestDecorator 解决流不可重复读。
 */
@Component
public class GatewaySmCryptoFilter implements GlobalFilter, Ordered {

  public static final String HEADER_SM_KEY = "X-Sm-Key";
  public static final String HEADER_SM_IV = "X-Sm-Iv";
  public static final String HEADER_SM_DIGEST = "X-Sm-Digest";
  public static final String HEADER_SM_ENCRYPTED = "X-Sm-Encrypted";
  public static final String HEADER_SM_MODE = "X-Sm-Mode";
  private static final Logger log = LoggerFactory.getLogger(GatewaySmCryptoFilter.class);
  private static final int MAX_CACHED_PATHS = 2048;
  private static final long MAX_CRYPTO_BODY_BYTES = 2 * 1024 * 1024L;

  private final GatewayCryptoProperties props;
  private final KonaSmCryptoSupport crypto;
  private final ObjectMapper objectMapper;
  private final AntPathMatcher pathMatcher = new AntPathMatcher();
  private final Map<String, RuleDecision> ruleCache = new ConcurrentHashMap<>();

  public GatewaySmCryptoFilter(
      GatewayCryptoProperties props,
      KonaSmCryptoSupport crypto,
      ObjectMapper objectMapper) {
    this.props = props;
    this.crypto = crypto;
    this.objectMapper = objectMapper;
  }

  private static ServerHttpRequest rebuildRequestWithPlainBody(
      ServerHttpRequest original, DataBufferFactory factory, byte[] plainBytes) {
    HttpHeaders headers = new HttpHeaders();
    headers.putAll(original.getHeaders());
    headers.remove(HttpHeaders.TRANSFER_ENCODING);
    headers.setContentLength(plainBytes.length);
    if (headers.getContentType() == null) {
      headers.setContentType(MediaType.APPLICATION_JSON);
    }

    return new ServerHttpRequestDecorator(original) {
      @Override
      public HttpHeaders getHeaders() {
        return headers;
      }

      @Override
      public Flux<DataBuffer> getBody() {
        return Flux.defer(() -> Mono.just(factory.wrap(plainBytes)));
      }
    };
  }

  @Override
  public int getOrder() {
    // 必须小于 NettyWriteResponseFilter(-1)，且在 gatewayAuthAndEdgeFilter 之后
    return Ordered.HIGHEST_PRECEDENCE + 10;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    if (!props.isEnabled() || HttpMethod.OPTIONS.equals(exchange.getRequest().getMethod())) {
      return chain.filter(exchange);
    }

    String path = exchange.getRequest().getURI().getPath();
    RuleDecision decision = resolveRuleCached(path);
    if (!decision.encrypt()) {
      return chain.filter(exchange);
    }

    long contentLength = exchange.getRequest().getHeaders().getContentLength();
    if (contentLength > MAX_CRYPTO_BODY_BYTES) {
      return reject(exchange, HttpStatus.PAYLOAD_TOO_LARGE, WebError.BAD_REQUEST, "加密报文超出 2MB 上限");
    }

    String smKeyHeader = exchange.getRequest().getHeaders().getFirst(HEADER_SM_KEY);
    if (smKeyHeader == null || smKeyHeader.isBlank()) {
      return reject(exchange, HttpStatus.BAD_REQUEST, WebError.BAD_REQUEST, "缺少国密会话密钥头 X-Sm-Key");
    }

    final byte[] sm4Key;
    try {
      sm4Key = crypto.sm2Decrypt(smKeyHeader);
    } catch (Exception ex) {
      log.warn("网关 SM2 解密 X-Sm-Key 失败: path={}, err={}", path, ex.getMessage());
      return reject(exchange, HttpStatus.BAD_REQUEST, WebError.BAD_REQUEST, "国密密钥头 X-Sm-Key 无效");
    }

    boolean useCbc = "CBC".equalsIgnoreCase(exchange.getRequest().getHeaders().getFirst(HEADER_SM_MODE));
    ServerHttpResponse decoratedResponse = decorateResponse(exchange.getResponse(), sm4Key, decision.digest(), useCbc);
    boolean hasBody = !HttpMethod.GET.equals(exchange.getRequest().getMethod())
        && !HttpMethod.DELETE.equals(exchange.getRequest().getMethod());
    if (!hasBody) {
      return chain.filter(exchange.mutate().response(decoratedResponse).build());
    }

    DataBufferFactory bufferFactory = exchange.getResponse().bufferFactory();
    return DataBufferUtils.join(exchange.getRequest().getBody())
        .defaultIfEmpty(bufferFactory.allocateBuffer(0))
        .flatMap(dataBuffer -> {
          byte[] cipherBytes = new byte[dataBuffer.readableByteCount()];
          dataBuffer.read(cipherBytes);
          DataBufferUtils.release(dataBuffer);

          if (cipherBytes.length == 0) {
            return chain.filter(exchange.mutate().response(decoratedResponse).build());
          }
          if (cipherBytes.length > MAX_CRYPTO_BODY_BYTES) {
            return reject(exchange, HttpStatus.PAYLOAD_TOO_LARGE, WebError.BAD_REQUEST, "加密报文超出 2MB 上限");
          }

          String ivBase64 = exchange.getRequest().getHeaders().getFirst(HEADER_SM_IV);
          if (ivBase64 == null || ivBase64.isBlank()) {
            return reject(exchange, HttpStatus.BAD_REQUEST, WebError.BAD_REQUEST, "缺少国密随机向量头 X-Sm-Iv");
          }

          byte[] plainBytes;
          try {
            byte[] iv = Base64.getDecoder().decode(ivBase64.trim());
            if (decision.digest()) {
              String digestHex = exchange.getRequest().getHeaders().getFirst(HEADER_SM_DIGEST);
              if (!crypto.verifySm3Hex(iv, cipherBytes, digestHex)) {
                return reject(exchange, HttpStatus.BAD_REQUEST, WebError.BAD_REQUEST, "SM3 报文摘要校验失败，报文可能被篡改");
              }
            }
            plainBytes = useCbc ? crypto.sm4CbcDecrypt(sm4Key, iv, cipherBytes) : crypto.sm4GcmDecrypt(sm4Key, iv, cipherBytes);
          } catch (Exception ex) {
            log.warn("网关 SM4-GCM 解密请求体失败: path={}, err={}", path, ex.getMessage());
            return reject(exchange, HttpStatus.BAD_REQUEST, WebError.BAD_REQUEST, "国密报文解密失败");
          }

          ServerHttpRequest decoratedRequest = rebuildRequestWithPlainBody(
              exchange.getRequest(), bufferFactory, plainBytes);
          return chain.filter(exchange.mutate().request(decoratedRequest).response(decoratedResponse).build());
        });
  }

  private ServerHttpResponse decorateResponse(
      ServerHttpResponse original, byte[] sm4Key, boolean withDigest, boolean useCbc) {
    DataBufferFactory factory = original.bufferFactory();
    return new ServerHttpResponseDecorator(original) {
      @Override
      public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
        MediaType ct = getDelegate().getHeaders().getContentType();
        if (ct != null && (MediaType.TEXT_EVENT_STREAM.isCompatibleWith(ct)
            || MediaType.APPLICATION_OCTET_STREAM.isCompatibleWith(ct))) {
          return super.writeWith(body);
        }
        if (body instanceof Flux || body instanceof Mono) {
          return DataBufferUtils.join(Flux.from(body))
              .defaultIfEmpty(factory.allocateBuffer(0))
              .flatMap(buf -> {
                byte[] plain = new byte[buf.readableByteCount()];
                buf.read(plain);
                DataBufferUtils.release(buf);

                if (plain.length == 0) {
                  return super.writeWith(Mono.empty());
                }
                if (plain.length > MAX_CRYPTO_BODY_BYTES) {
                  return Mono.error(new IllegalStateException("响应报文超出 2MB 国密加密上限"));
                }
                byte[] respIv = useCbc ? KonaSmCryptoSupport.randomIv16() : KonaSmCryptoSupport.randomIv12();
                byte[] cipherBytes = useCbc ? crypto.sm4CbcEncrypt(sm4Key, respIv, plain) : crypto.sm4GcmEncrypt(sm4Key, respIv, plain);

                HttpHeaders respHeaders = getDelegate().getHeaders();
                respHeaders.set(HEADER_SM_ENCRYPTED, "1");
                respHeaders.set(HEADER_SM_IV, Base64.getEncoder().encodeToString(respIv));
                if (withDigest) {
                  respHeaders.set(HEADER_SM_DIGEST, crypto.sm3Hex(respIv, cipherBytes));
                }
                respHeaders.remove(HttpHeaders.TRANSFER_ENCODING);
                respHeaders.setContentLength(cipherBytes.length);
                respHeaders.setContentType(MediaType.APPLICATION_OCTET_STREAM);

                return super.writeWith(Mono.just(factory.wrap(cipherBytes)));
              });
        }
        return super.writeWith(body);
      }
    };
  }

  private RuleDecision resolveRuleCached(String path) {
    RuleDecision cached = ruleCache.get(path);
    if (cached != null) {
      return cached;
    }
    RuleDecision computed = resolveRule(path);
    if (ruleCache.size() < MAX_CACHED_PATHS) {
      ruleCache.putIfAbsent(path, computed);
    }
    return computed;
  }

  private RuleDecision resolveRule(String path) {
    if (props.getExcludePaths() != null) {
      for (String ex : props.getExcludePaths()) {
        if (pathMatcher.match(ex, path)) {
          return new RuleDecision(false, false);
        }
      }
    }
    if (props.getRules() != null) {
      for (GatewayCryptoProperties.CryptoRule r : props.getRules()) {
        if (r.getPath() != null && pathMatcher.match(r.getPath(), path)) {
          return new RuleDecision(r.isEncrypt(), r.isDigest());
        }
      }
    }
    return new RuleDecision(true, props.isRequireDigest());
  }

  private Mono<Void> reject(ServerWebExchange exchange, HttpStatus status, WebError err, String msg) {
    ServerHttpResponse resp = exchange.getResponse();
    resp.setStatusCode(status);
    resp.getHeaders().setContentType(MediaType.APPLICATION_JSON);
    byte[] bytes;
    try {
      bytes = objectMapper.writeValueAsBytes(ApiResult.failure(err, msg));
    } catch (Exception e) {
      bytes = ("{\"isSuccess\":false,\"code\":\"" + err.code() + "\",\"message\":\"" + msg + "\"}")
          .getBytes(StandardCharsets.UTF_8);
    }
    return resp.writeWith(Mono.just(resp.bufferFactory().wrap(bytes)));
  }

  private record RuleDecision(boolean encrypt, boolean digest) {
  }
}
