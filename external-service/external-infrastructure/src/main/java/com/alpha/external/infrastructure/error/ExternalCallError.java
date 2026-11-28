package com.alpha.external.infrastructure.error;

import com.alpha.core.exception.ErrorDefinition;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;

/**
 * 外部调用基础设施错误码。
 * 只描述 HTTP/网络调用过程中的技术错误，
 * 不包含具体外部系统的业务错误。
 */

@AllArgsConstructor(access = AccessLevel.PRIVATE)
public enum ExternalCallError implements ErrorDefinition {

  CONNECTION_FAILED("SERVICE.INTEGRATION.0101", "外部服务连接失败"),
  TIMEOUT("SERVICE.INTEGRATION.0102", "外部服务调用超时"),
  HTTP_STATUS_ERROR("SERVICE.INTEGRATION.0103", "外部服务返回异常HTTP状态"),
  REQUEST_FAILED("SERVICE.INTEGRATION.0104", "外部服务请求执行失败"),
  RESPONSE_READ_FAILED("SERVICE.INTEGRATION.0105", "外部服务响应读取失败"),
  INVALID_RESPONSE("SERVICE.INTEGRATION.0106", "外部服务响应报文无效"),
  UNKNOWN_ERROR("SERVICE.INTEGRATION.0107", "未知错误"),
  REMOTE_SERVICE_ERROR("SERVICE.INTEGRATION.0108", "外部服务返回异常");

  private final String code;
  private final String message;

  @Override
  public String code() {
    return code;
  }

  @Override
  public String message() {
    return message;
  }
}
