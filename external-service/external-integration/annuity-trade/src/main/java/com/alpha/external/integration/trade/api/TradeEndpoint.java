package com.alpha.external.integration.trade.api;

import java.lang.annotation.*;

/**
 * 声明一个外部交易 DTO 的交易编号及报文角色。
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface TradeEndpoint {
  String code();

  Type type();

  enum Type {
    REQUEST,
    RESPONSE,
  }
}
