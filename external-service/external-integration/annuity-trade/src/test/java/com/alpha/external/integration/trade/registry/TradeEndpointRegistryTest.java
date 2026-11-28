package com.alpha.external.integration.trade.registry;

import com.alpha.external.integration.trade.config.ExternalTradeProperties;
import com.alpha.external.integration.trade.dto.Query5564Req;
import com.alpha.external.integration.trade.dto.Query5564Resp;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TradeEndpointRegistryTest {

  private ObjectMapper objectMapper;

  @BeforeEach
  void setUp() {
    objectMapper = new ObjectMapper();
  }

  @Test
  @DisplayName("1. 正常场景：应通过 ExternalTradeProperties 扫描 @TradeEndpoint DTO 并建立双向索引")
  void shouldDiscoverTradeEndpointAndBuildBothIndexes() {
    TradeCodeRegistry registry = new TradeCodeRegistry(
        ExternalTradeProperties.defaults(),
        objectMapper
    );
    registry.afterPropertiesSet();

    TradeDefinition byReq = registry.getByRequestType(Query5564Req.class);
    assertThat(byReq.code()).isEqualTo("5564");
    assertThat(byReq.requestType()).isEqualTo(Query5564Req.class);
    assertThat(byReq.responseType()).isEqualTo(Query5564Resp.class);
    assertThat(byReq.responseJavaType().toCanonical())
        .contains("TradeRootResponse", "Query5564Resp");

    TradeDefinition byCode = registry.getByCode("5564");
    assertThat(byCode).isEqualTo(byReq);
    assertThat(registry.tradeCodes()).containsExactly("5564");
  }

  @Test
  @DisplayName("2. 查询异常：查询未注册的请求类型或未知交易码时应抛出 IllegalArgumentException")
  void shouldRejectUnregisteredRequestTypeAndUnknownCode() {
    TradeCodeRegistry registry = new TradeCodeRegistry(
        ExternalTradeProperties.defaults(),
        objectMapper
    );
    registry.afterPropertiesSet();

    assertThatThrownBy(() -> registry.getByRequestType(String.class))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Unregistered trade request DTO");

    assertThatThrownBy(() -> registry.getByCode("9999"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("No trade DTO definition found for TradeEndpoint: 9999");
  }

  @Test
  @DisplayName("3. 启动期校验：未扫描到任何定义且 failOnEmpty=true 时应快速失败")
  void shouldFailFastWhenNoTradeEndpointFound() {
    TradeCodeRegistry registry = new TradeCodeRegistry(
        List.of("com.alpha.external.integration.trade.nonexistent"),
        objectMapper,
        true
    );

    assertThatThrownBy(registry::afterPropertiesSet)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("No @TradeEndpoint DTOs discovered");
  }

  @Test
  @DisplayName("4. 启动期校验：允许空扫描时应初始化为空索引且不报错")
  void shouldAllowEmptyDiscoveryWhenFailOnEmptyIsFalse() {
    TradeCodeRegistry registry = new TradeCodeRegistry(
        List.of("com.alpha.external.integration.trade.nonexistent"),
        objectMapper,
        false
    );
    registry.afterPropertiesSet();

    assertThat(registry.tradeCodes()).isEmpty();
  }

  @Test
  @DisplayName("5. 启动期校验：缺少配对的 RESPONSE DTO 时应拒绝启动")
  void shouldFailWhenResponseDtoIsMissing() {
    TradeCodeRegistry registry = new TradeCodeRegistry(
        List.of("com.alpha.external.integration.trade.registry.invalid.missingres"),
        objectMapper,
        true
    );

    assertThatThrownBy(registry::afterPropertiesSet)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("must declare exactly one REQUEST and one RESPONSE DTO");
  }

  @Test
  @DisplayName("6. 启动期校验：REQUEST 泛型声明与实际 RESPONSE 类型不匹配时应拒绝启动")
  void shouldFailWhenResponseTypeMismatchesGenericDeclaration() {
    TradeCodeRegistry registry = new TradeCodeRegistry(
        List.of("com.alpha.external.integration.trade.registry.invalid.mismatch"),
        objectMapper,
        true
    );

    assertThatThrownBy(registry::afterPropertiesSet)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("response type mismatch");
  }

  @Test
  @DisplayName("7. 启动期校验：同一交易码存在重复 REQUEST DTO 时应拒绝启动")
  void shouldFailWhenDuplicateRequestDtoExists() {
    TradeCodeRegistry registry = new TradeCodeRegistry(
        List.of("com.alpha.external.integration.trade.registry.invalid.duplicate"),
        objectMapper,
        true
    );

    assertThatThrownBy(registry::afterPropertiesSet)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Duplicate REQUEST DTO for TradeEndpoint");
  }

  @Test
  @DisplayName("8. 启动期校验：REQUEST DTO 未实现 TradeRequest 接口时应拒绝启动")
  void shouldFailWhenRequestDoesNotImplementTradeRequest() {
    TradeCodeRegistry registry = new TradeCodeRegistry(
        List.of("com.alpha.external.integration.trade.registry.invalid.notimpl"),
        objectMapper,
        true
    );

    assertThatThrownBy(registry::afterPropertiesSet)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("REQUEST DTO must implement TradeRequest<R>");
  }
}
