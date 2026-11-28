package com.alpha.external.integration.trade.protocol;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;

/**
 * 外部交易系统响应报文头。
 */
public record TradeResponseHead(
    @JsonProperty("TradeTime") String tradeTime,
    @JsonProperty("TradeDate") String tradeDate,
    @JsonProperty("TradeCode") String tradeCode,
    @JsonProperty("Reserved") String reserved,
    @JsonProperty("ReqSerialNo") String reqSerialNo,
    @JsonProperty("StatusInfo") StatusInfo statusInfo,
    @JsonProperty("TradeSource") TradeSource tradeSource
) implements Serializable {

  public record StatusInfo(
      @JsonProperty("MsgCode") String msgCode,
      @JsonProperty("MsgType") String msgType,
      @JsonProperty("MsgInfo") String msgInfo
  ) implements Serializable {
  }
}
