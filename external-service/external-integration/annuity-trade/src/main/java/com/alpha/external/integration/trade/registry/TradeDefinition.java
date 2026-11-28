package com.alpha.external.integration.trade.registry;

import com.alpha.external.integration.trade.api.TradeRequest;
import com.fasterxml.jackson.databind.JavaType;

import java.util.Objects;

/**
 * 单笔外部交易的不可变元数据，由 TradeCodeRegistry 在启动时构建。
 */
public record TradeDefinition(
    String code,
    Class<? extends TradeRequest<?>> requestType,
    Class<?> responseType,
    JavaType responseJavaType
) {
  public TradeDefinition {
    Objects.requireNonNull(code, "code");
    Objects.requireNonNull(requestType, "requestType");
    Objects.requireNonNull(responseType, "responseType");
    Objects.requireNonNull(responseJavaType, "responseJavaType");
    if (code.isBlank()) {
      throw new IllegalArgumentException("Trade code must not be blank");
    }
  }
}
