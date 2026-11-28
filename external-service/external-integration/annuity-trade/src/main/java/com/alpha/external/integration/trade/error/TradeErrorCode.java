package com.alpha.external.integration.trade.error;

import com.alpha.core.exception.ErrorDefinition;

public enum TradeErrorCode implements ErrorDefinition {

  INVALID_REQUEST("TRADE.0001", "Trade request must not be null"),
  UNKNOWN_TRADE_CODE("TRADE.0002", "Trade code is not registered"),
  UNSUPPORTED_REQUEST("TRADE.0003", "Trade request type is not registered"),
  REMOTE_CALL_FAILED("TRADE.0004", "External trade system call failed"),
  EMPTY_RESPONSE("TRADE.0005", "External trade system returned an empty response"),
  INVALID_RESPONSE("TRADE.0006", "External trade system returned an invalid response"),
  REMOTE_BUSINESS_REJECTED("TRADE.1001", "External trade system rejected the business request");

  private final String code;
  private final String message;

  TradeErrorCode(String code, String message) {
    this.code = code;
    this.message = message;
  }

  @Override
  public String code() {
    return code;
  }

  @Override
  public String message() {
    return message;
  }
}
