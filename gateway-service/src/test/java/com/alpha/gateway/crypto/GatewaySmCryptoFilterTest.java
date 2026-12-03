package com.alpha.gateway.crypto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class GatewaySmCryptoFilterTest {

  private static GatewayCryptoProperties enabledProps() {
    GatewayCryptoProperties props = new GatewayCryptoProperties();
    props.setEnabled(true);
    props.setRequireDigest(true);
    props.setSm2PublicKey("MFkwEwYHKoZIzj0CAQYIKoEcz1UBgi0DQgAEJjfLBimNFel0deekCofp5jm+Equ2Q6ezDxWjy7T1XmUu9/ixZGsZCJ/7FpaVXos4PVhY2/ZlfXQI4C4f+UggHw==");
    props.setSm2PrivateKey("MIGHAgEAMBMGByqGSM49AgEGCCqBHM9VAYItBG0wawIBAQQg71aCBIavJRt36FToo9MjIDUnm/4irXZUKmc67nXKgRahRANCAAQmN8sGKY0V6XR156QKh+nmOb4Sq7ZDp7MPFaPLtPVeZS73+LFkaxkIn/sWlpVeizg9WFjb9mV9dAjgLh/5SCAf");
    return props;
  }

  @Test
  void shouldDecryptRequestRebuildRepeatableBodyAndEncryptResponse() {
    GatewayCryptoProperties props = enabledProps();
    KonaSmCryptoSupport crypto = new KonaSmCryptoSupport(props);
    GatewaySmCryptoFilter filter = new GatewaySmCryptoFilter(props, crypto, new ObjectMapper());

    byte[] sm4Key = new byte[16];
    for (int i = 0; i < 16; i++) sm4Key[i] = (byte) (i + 1);
    byte[] reqIv = KonaSmCryptoSupport.randomIv12();
    byte[] plainReq = "{\"username\":\"op1\",\"planCode\":\"PLAN-ST-1\"}".getBytes(StandardCharsets.UTF_8);
    byte[] cipherReq = crypto.sm4GcmEncrypt(sm4Key, reqIv, plainReq);

    MockServerHttpRequest request = MockServerHttpRequest.post("/api/v1/auth/login")
        .header(GatewaySmCryptoFilter.HEADER_SM_KEY, crypto.sm2Encrypt(sm4Key))
        .header(GatewaySmCryptoFilter.HEADER_SM_IV, Base64.getEncoder().encodeToString(reqIv))
        .header(GatewaySmCryptoFilter.HEADER_SM_DIGEST, crypto.sm3Hex(reqIv, cipherReq))
        .contentType(MediaType.APPLICATION_OCTET_STREAM)
        .body(Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(cipherReq)));
    MockServerWebExchange exchange = MockServerWebExchange.from(request);

    AtomicReference<String> downstreamRead1 = new AtomicReference<>();
    AtomicReference<String> downstreamRead2 = new AtomicReference<>();
    GatewayFilterChain chain = ex -> DataBufferUtils.join(ex.getRequest().getBody())
        .flatMap(buf -> {
          byte[] b1 = new byte[buf.readableByteCount()];
          buf.read(b1);
          DataBufferUtils.release(buf);
          downstreamRead1.set(new String(b1, StandardCharsets.UTF_8));
          // 验证第二次读取依然可读（解决流不可重复读问题）
          return DataBufferUtils.join(ex.getRequest().getBody());
        })
        .flatMap(buf2 -> {
          byte[] b2 = new byte[buf2.readableByteCount()];
          buf2.read(b2);
          DataBufferUtils.release(buf2);
          downstreamRead2.set(new String(b2, StandardCharsets.UTF_8));

          byte[] respPlain = "{\"isSuccess\":true}".getBytes(StandardCharsets.UTF_8);
          return ex.getResponse().writeWith(Mono.just(ex.getResponse().bufferFactory().wrap(respPlain)));
        });

    filter.filter(exchange, chain).block();

    assertThat(downstreamRead1.get()).isEqualTo("{\"username\":\"op1\",\"planCode\":\"PLAN-ST-1\"}");
    assertThat(downstreamRead2.get()).isEqualTo(downstreamRead1.get());
    assertThat(exchange.getResponse().getHeaders().getFirst(GatewaySmCryptoFilter.HEADER_SM_ENCRYPTED)).isEqualTo("1");

    byte[] respIv = Base64.getDecoder().decode(exchange.getResponse().getHeaders().getFirst(GatewaySmCryptoFilter.HEADER_SM_IV));
    // 从 MockServerHttpResponse 读取原始加密字节并验签解密
    byte[] rawCipher = DataBufferUtils.join(exchange.getResponse().getBody())
        .map(buf -> {
          byte[] arr = new byte[buf.readableByteCount()];
          buf.read(arr);
          DataBufferUtils.release(buf);
          return arr;
        }).block();
    assertThat(crypto.verifySm3Hex(respIv, rawCipher, exchange.getResponse().getHeaders().getFirst(GatewaySmCryptoFilter.HEADER_SM_DIGEST))).isTrue();
    assertThat(new String(crypto.sm4GcmDecrypt(sm4Key, respIv, rawCipher), StandardCharsets.UTF_8))
        .isEqualTo("{\"isSuccess\":true}");
  }

  @Test
  void shouldRejectTamperedDigestWith400() {
    GatewayCryptoProperties props = enabledProps();
    props.setExcludePaths(List.of("/public/**"));
    KonaSmCryptoSupport crypto = new KonaSmCryptoSupport(props);
    GatewaySmCryptoFilter filter = new GatewaySmCryptoFilter(props, crypto, new ObjectMapper());

    byte[] sm4Key = new byte[16];
    byte[] iv = KonaSmCryptoSupport.randomIv12();
    byte[] cipherReq = crypto.sm4GcmEncrypt(sm4Key, iv, "{}".getBytes(StandardCharsets.UTF_8));

    MockServerHttpRequest request = MockServerHttpRequest.post("/api/v1/bff/internet/workspace/summary")
        .header(GatewaySmCryptoFilter.HEADER_SM_KEY, crypto.sm2Encrypt(sm4Key))
        .header(GatewaySmCryptoFilter.HEADER_SM_IV, Base64.getEncoder().encodeToString(iv))
        .header(GatewaySmCryptoFilter.HEADER_SM_DIGEST, "0000bad0000")
        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM_VALUE)
        .body(Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(cipherReq)));
    MockServerWebExchange exchange = MockServerWebExchange.from(request);

    filter.filter(exchange, ex -> Mono.empty()).block();
    assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
  }
}
