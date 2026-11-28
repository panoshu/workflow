package com.alpha.core.observability.starter.web;

import com.alpha.core.observability.api.BusinessIdValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("BusinessIdHeaderResolver HTTP 入站头解析与冲突防线测试")
class BusinessIdHeaderResolverTest {

  private BusinessIdHeaderResolver resolver;

  @BeforeEach
  void setUp() {
    resolver = new BusinessIdHeaderResolver(BusinessIdValidator.HEADER_NAME);
  }

  @Test
  @DisplayName("未携带任何相关请求头时应返回 null")
  void shouldReturnNullWhenNoHeadersPresent() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    assertThat(resolver.resolve(request)).isNull();
  }

  @Test
  @DisplayName("携带合法 X-Business-Id 时应正确解析并去除首尾空白")
  void shouldResolveValidCustomHeader() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader(BusinessIdValidator.HEADER_NAME, "  BUS202611280001  ");

    assertThat(resolver.resolve(request)).isEqualTo("BUS202611280001");
  }

  @Test
  @DisplayName("携带合法 W3C baggage（含可选分号属性与 URL 编码）时应正确提取 business-id")
  void shouldResolveValidW3cBaggageHeader() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader("baggage", "other-key=123, business-id=BUS202611280001;ttl=60, foo=bar");

    assertThat(resolver.resolve(request)).isEqualTo("BUS202611280001");
  }

  @Test
  @DisplayName("同时携带 X-Business-Id 与 W3C baggage 且值一致时应正常通过")
  void shouldAcceptMatchingCustomHeaderAndBaggage() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader(BusinessIdValidator.HEADER_NAME, "BUS202611280001");
    request.addHeader("baggage", "business-id=BUS202611280001");

    assertThat(resolver.resolve(request)).isEqualTo("BUS202611280001");
  }

  @Test
  @DisplayName("同时携带 X-Business-Id 与 W3C baggage 且值冲突时应抛出异常拒绝")
  void shouldRejectConflictingCustomHeaderAndBaggage() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader(BusinessIdValidator.HEADER_NAME, "BUS_AAA");
    request.addHeader("baggage", "business-id=BUS_BBB");

    assertThatThrownBy(() -> resolver.resolve(request))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("不一致");
  }

  @Test
  @DisplayName("重复出现多个 X-Business-Id 请求头时应拒绝（防 HTTP 参数污染）")
  void shouldRejectDuplicateCustomHeaders() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader(BusinessIdValidator.HEADER_NAME, "BUS_001");
    request.addHeader(BusinessIdValidator.HEADER_NAME, "BUS_002");

    assertThatThrownBy(() -> resolver.resolve(request))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("不允许重复");
  }

  @Test
  @DisplayName("请求头存在但为空字符串或包含非法注入字符时应拒绝")
  void shouldRejectBlankOrMalformedHeader() {
    MockHttpServletRequest blankReq = new MockHttpServletRequest();
    blankReq.addHeader(BusinessIdValidator.HEADER_NAME, "   ");
    assertThatThrownBy(() -> resolver.resolve(blankReq))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("不能为空");

    MockHttpServletRequest injectionReq = new MockHttpServletRequest();
    injectionReq.addHeader(BusinessIdValidator.HEADER_NAME, "BUS001\r\nFake-Log: true");
    assertThatThrownBy(() -> resolver.resolve(injectionReq))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("非法 businessId");
  }
}
