package com.alpha.external.api.dto;

/**
 * 交易发起方上下文。
 *
 * <p>调用方只需表达"谁在哪个渠道发起交易"，不感知外部报文头的字段名、结构与默认值；
 * 具体报文头由基础设施层据此组装。</p>
 */
public record TradeHeadDTO(
    String tellerNo,
    String tellerName,
    String channel
) {

  /**
   * 未指定任何上下文，外部报文头使用系统默认值。
   */
  public static final TradeHeadDTO EMPTY = new TradeHeadDTO(null, null, null);
}
