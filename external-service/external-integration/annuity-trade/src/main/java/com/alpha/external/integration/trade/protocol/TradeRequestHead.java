package com.alpha.external.integration.trade.protocol;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 外部交易系统请求报文头。
 */
public record TradeRequestHead(
    @JsonProperty("TradeTime") String tradeTime,
    @JsonProperty("TradeDate") String tradeDate,
    @JsonProperty("TradeCode") String tradeCode,
    @JsonProperty("Reserved") String reserved,
    @JsonProperty("TradeSource") TradeSource tradeSource
) implements Serializable {

  private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HHmmss");
  private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");

  public static TradeRequestHead of(String tradeCode, String reserved, TradeSource tradeSource) {
    LocalDateTime now = LocalDateTime.now();
    return new TradeRequestHead(
        now.format(TIME_FORMAT),
        now.format(DATE_FORMAT),
        tradeCode,
        reserved,
        tradeSource
    );
  }

  public TradeRequestHead withTeller(String tellerNo, String tellerName) {
    return new TradeRequestHead(
        tradeTime, tradeDate, tradeCode, reserved,
        tradeSource.withTeller(tellerNo, tellerName)
    );
  }

  public TradeRequestHead withChannel(String channel) {
    return new TradeRequestHead(
        tradeTime, tradeDate, tradeCode, reserved, tradeSource.withChannel(channel)
    );
  }
}
