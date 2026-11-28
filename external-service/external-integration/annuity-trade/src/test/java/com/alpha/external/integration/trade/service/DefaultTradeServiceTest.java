package com.alpha.external.integration.trade.service;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.SystemException;
import com.alpha.external.integration.trade.api.TradeRequest;
import com.alpha.external.integration.trade.client.TradeApiClient;
import com.alpha.external.integration.trade.config.ExternalTradeProperties;
import com.alpha.external.integration.trade.dto.Query5564Req;
import com.alpha.external.integration.trade.dto.Query5564Resp;
import com.alpha.external.integration.trade.protocol.TradeRootRequest;
import com.alpha.external.integration.trade.protocol.TradeRootResponse;
import com.alpha.external.integration.trade.registry.TradeCodeRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DefaultTradeServiceTest {

  private ObjectMapper objectMapper;
  private TradeApiClient client;
  private TradeCodeRegistry registry;
  private DefaultTradeService service;

  @BeforeEach
  void setUp() {
    objectMapper = new ObjectMapper();
    ExternalTradeProperties properties = ExternalTradeProperties.defaults();
    registry = new TradeCodeRegistry(properties, objectMapper);
    registry.afterPropertiesSet();

    client = mock(TradeApiClient.class);
    service = new DefaultTradeService(client, registry, properties, objectMapper);
  }

  @Test
  @DisplayName("1. 正常场景：应使用配置默认值组装请求信封并反序列化响应体")
  void shouldAssembleRequestEnvelopeWithPropertiesAndDeserializeResponse() throws Exception {
    JsonNode json = objectMapper.readTree("""
        {
          "AppResponse": {
            "AppRspHead": {
              "TradeCode": "5564",
              "StatusInfo": { "MsgCode": "0000", "MsgType": "S", "MsgInfo": "success" }
            },
            "AppRspBody": {
              "TotalCount": 1,
              "BeginRecordPos": 1,
              "RecordCount": 20,
              "HasMoreFlag": "0",
              "QYKHH": "customer-1",
              "QYJHBH": "plan-1"
            }
          }
        }
        """);
    when(client.execute(any())).thenReturn(json);

    Query5564Req req = new Query5564Req("customer-1", "plan-1", "annuity-1", "account-1", 1, 20);
    TradeRootResponse<Query5564Resp> response = service.execute(req);

    // 断言入参报文信封（验证 TradeCode 与 ExternalTradeProperties 默认来源参数）
    @SuppressWarnings("unchecked")
    ArgumentCaptor<TradeRootRequest<Query5564Req>> captor = ArgumentCaptor.forClass(TradeRootRequest.class);
    verify(client).execute(captor.capture());

    var appRequest = captor.getValue().appRequest();
    assertThat(appRequest.head().tradeCode()).isEqualTo("5564");
    assertThat(appRequest.head().reserved()).isEqualTo("7");
    assertThat(appRequest.head().tradeSource().organName()).isEqualTo("股份有限公司");
    assertThat(appRequest.head().tradeSource().tradeChannel()).isEqualTo("7");
    assertThat(appRequest.head().tradeSource().tellerNo()).isEqualTo("sys");
    assertThat(appRequest.body()).isEqualTo(req);

    // 断言响应解包
    assertThat(response.isSuccess()).isTrue();
    assertThat(response.requireData().enterpriseCustomerNo()).isEqualTo("customer-1");
  }

  @Test
  @DisplayName("2. 自定义配置场景：覆盖 SourceProperties 后应透传到请求报文头")
  void shouldUseCustomSourcePropertiesInRequestHead() throws Exception {
    ExternalTradeProperties customProps = new ExternalTradeProperties(
        List.of("com.external.integration.trade.dto"),
        true,
        "9",
        new ExternalTradeProperties.SourceProperties(
            "net-hz", "杭州分公司", "002", "hz", "杭州", "8", "张三", "T888", "org-hz"
        )
    );
    DefaultTradeService customService = new DefaultTradeService(client, registry, customProps, objectMapper);

    JsonNode json = objectMapper.readTree("""
        {
          "AppResponse": {
            "AppRspHead": {
              "TradeCode": "5564",
              "StatusInfo": { "MsgCode": "0000", "MsgType": "S", "MsgInfo": "success" }
            },
            "AppRspBody": { "TotalCount": 0, "BeginRecordPos": 1, "RecordCount": 10, "HasMoreFlag": "0" }
          }
        }
        """);
    when(client.execute(any())).thenReturn(json);

    customService.execute(new Query5564Req("c1", "p1", "a1", "acc1", 1, 10));

    @SuppressWarnings("unchecked")
    ArgumentCaptor<TradeRootRequest<Query5564Req>> captor = ArgumentCaptor.forClass(TradeRootRequest.class);
    verify(client).execute(captor.capture());

    var head = captor.getValue().appRequest().head();
    assertThat(head.reserved()).isEqualTo("9");
    assertThat(head.tradeSource().organName()).isEqualTo("杭州分公司");
    assertThat(head.tradeSource().tellerNo()).isEqualTo("T888");
    assertThat(head.tradeSource().tradeChannel()).isEqualTo("8");
  }

  @Test
  @DisplayName("3. 业务失败场景：外部返回非 0000 状态码时 requireData() 应抛出 BusinessException")
  void shouldThrowBusinessExceptionWhenRemoteReturnsErrorCode() throws Exception {
    JsonNode errorJson = objectMapper.readTree("""
        {
          "AppResponse": {
            "AppRspHead": {
              "TradeCode": "5564",
              "StatusInfo": { "MsgCode": "E999", "MsgType": "E", "MsgInfo": "计划不存在" }
            },
            "AppRspBody": null
          }
        }
        """);
    when(client.execute(any())).thenReturn(errorJson);

    TradeRootResponse<Query5564Resp> response = service.execute(
        new Query5564Req("customer-1", "plan-1", "annuity-1", "account-1", 1, 20)
    );

    assertThat(response.isSuccess()).isFalse();
    assertThat(response.getErrorCode()).isEqualTo("E999");
    assertThatThrownBy(response::requireData)
        .isInstanceOf(BusinessException.class);
  }

  @Test
  @DisplayName("4. 远程调用异常：底层客户端抛出运行时异常时应包装为 SystemException")
  void shouldThrowSystemExceptionWhenClientFails() {
    when(client.execute(any())).thenThrow(new RuntimeException("Connection timeout"));

    assertThatThrownBy(() -> service.execute(
        new Query5564Req("customer-1", "plan-1", "annuity-1", "account-1", 1, 20)
    )).isInstanceOf(SystemException.class);
  }

  @Test
  @DisplayName("5. 空响应异常：返回 null 或 NullNode 时应抛出 SystemException")
  void shouldThrowSystemExceptionWhenResponseIsEmpty() {
    when(client.execute(any())).thenReturn(NullNode.getInstance());

    assertThatThrownBy(() -> service.execute(
        new Query5564Req("customer-1", "plan-1", "annuity-1", "account-1", 1, 20)
    )).isInstanceOf(SystemException.class);
  }

  @Test
  @DisplayName("6. 反序列化异常：返回非法 JSON 结构时应抛出 SystemException")
  void shouldThrowSystemExceptionWhenResponseMalformed() throws Exception {
    JsonNode malformedJson = objectMapper.readTree("""
        { "AppResponse": "INVALID_STRING_INSTEAD_OF_OBJECT" }
        """);
    when(client.execute(any())).thenReturn(malformedJson);

    assertThatThrownBy(() -> service.execute(
        new Query5564Req("customer-1", "plan-1", "annuity-1", "account-1", 1, 20)
    )).isInstanceOf(SystemException.class);
  }

  @Test
  @DisplayName("7. 未注册请求 DTO：传入未标注 @TradeCode 的请求时应统一抛出 SystemException")
  void shouldRejectUnregisteredRequest() {
    record UnregisteredReq() implements TradeRequest<String> {
    }

    assertThatThrownBy(() -> service.execute(new UnregisteredReq()))
        .isInstanceOf(SystemException.class);
    verifyNoInteractions(client);
  }
}
