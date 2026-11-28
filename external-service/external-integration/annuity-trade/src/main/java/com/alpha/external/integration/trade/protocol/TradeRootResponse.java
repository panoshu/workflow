package com.alpha.external.integration.trade.protocol;

import com.alpha.core.exception.BusinessException;
import com.alpha.external.integration.trade.error.TradeErrorCode;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;
import java.util.Optional;

/**
 * 外部交易系统响应信封。
 */
public record TradeRootResponse<T>(
    @JsonProperty("AppResponse") AppResponse<T> appResponse
) implements Serializable {

  @JsonIgnore
  private TradeResponseHead.StatusInfo statusInfo() {
    return Optional.ofNullable(appResponse)
        .map(AppResponse::head)
        .map(TradeResponseHead::statusInfo)
        .orElse(null);
  }

  @JsonIgnore
  public boolean isSuccess() {
    return "0000".equals(Optional.ofNullable(statusInfo())
        .map(TradeResponseHead.StatusInfo::msgCode)
        .orElse(null));
  }

  @JsonIgnore
  public String getErrorCode() {
    return isSuccess() ? null : Optional.ofNullable(statusInfo())
        .map(TradeResponseHead.StatusInfo::msgCode)
        .orElse("MISSING");
  }

  @JsonIgnore
  public String getErrorMsg() {
    return isSuccess() ? null : Optional.ofNullable(statusInfo())
        .map(TradeResponseHead.StatusInfo::msgInfo)
        .filter(message -> !message.isBlank())
        .orElse("Unknown error");
  }

  /**
   * 获取业务数据；外部交易返回失败时抛出 TradeCallException。
   */
  @JsonIgnore
  public T requireData() {
    if (!isSuccess()) {
      throw new BusinessException(TradeErrorCode.REMOTE_BUSINESS_REJECTED)
          .withLogDetail("RemoteCode: %s, RemoteMessage: %s".formatted(getErrorCode(), getErrorMsg()));
    }
    return Optional.ofNullable(appResponse).map(AppResponse::body).orElse(null);
  }

  public record AppResponse<T>(
      @JsonProperty("AppRspHead") TradeResponseHead head,
      @JsonProperty("AppRspBody") T body
  ) implements Serializable {
  }
}
