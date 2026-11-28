package com.alpha.external.integration.trade.protocol;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;

/**
 * 外部交易系统请求信封：AppRequest -> 报文头 + 业务体。
 */
public record TradeRootRequest<T>(
    @JsonProperty("AppRequest") AppRequest<T> appRequest
) implements Serializable {

  public static <T> TradeRootRequest<T> assemble(TradeRequestHead head, T body) {
    return new TradeRootRequest<>(new AppRequest<>(head, body));
  }

  public record AppRequest<T>(
      @JsonProperty("AppReqHead") TradeRequestHead head,
      @JsonProperty("AppReqBody") T body
  ) implements Serializable {
  }
}
