package com.alpha.external.integration.trade.protocol;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;

/**
 * 外部交易系统来源信息（机构、网点、柜员、渠道）。
 * 纯粹的协议数据载体，默认值由 ExternalTradeProperties 提供。
 */
public record TradeSource(
    @JsonProperty("NetworkName") String networkName,
    @JsonProperty("OrganName") String organName,
    @JsonProperty("NetworkNo") String networkNo,
    @JsonProperty("ZoneNo") String zoneNo,
    @JsonProperty("ZoneName") String zoneName,
    @JsonProperty("TradeChannel") String tradeChannel,
    @JsonProperty("TellerName") String tellerName,
    @JsonProperty("TellerNo") String tellerNo,
    @JsonProperty("OrganNo") String organNo
) implements Serializable {

  public TradeSource withTeller(String tellerNo, String tellerName) {
    return new TradeSource(
        networkName, organName, networkNo, zoneNo, zoneName, tradeChannel,
        tellerName, tellerNo, organNo
    );
  }

  public TradeSource withChannel(String channel) {
    return new TradeSource(
        networkName, organName, networkNo, zoneNo, zoneName, channel,
        tellerName, tellerNo, organNo
    );
  }
}
