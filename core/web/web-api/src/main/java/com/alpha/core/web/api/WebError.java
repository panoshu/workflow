package com.alpha.core.web.api;

import com.alpha.core.exception.ErrorDefinition;

/**
 * WebError
 *
 * @author <a href="mailto: admin@panoshu.top">panoshu</a>
 * @since 2026/11/23 23:30
 */
public enum WebError implements ErrorDefinition {
  // ==================== 通用成功（通常用于统一响应封装） ====================
  SUCCESS("WEB.0000", "操作成功"),

  // ==================== 客户端请求错误 4xx 系列（WEB.0001-WEB.0049） ====================
  BAD_REQUEST("WEB.0001", "请求参数错误"),
  UNAUTHORIZED("WEB.0002", "未登录或登录已过期"),
  FORBIDDEN("WEB.0003", "无权限访问"),
  NOT_FOUND("WEB.0004", "请求资源不存在"),
  METHOD_NOT_ALLOWED("WEB.0005", "请求方法不允许"),
  TOO_MANY_REQUESTS("WEB.0006", "请求过于频繁，请稍后再试"),

  // ==================== 系统执行错误 5xx 系列（WEB.0050-WEB.0099） ====================
  INTERNAL_SERVER_ERROR("WEB.0050", "系统开小差了，请稍后再试"),
  SERVICE_DEGRADATION("WEB.0051", "系统负载过高，服务降级"),
  REMOTE_SERVICE_ERROR("WEB.0052", "第三方服务调用失败"),
  NETWORK_ERROR("WEB.0053", "网络异常，请稍后再试"),
  CONCURRENCY_ERROR("WEB.0054", "并发错误"),
  TIMEOUT_ERROR("WEB.0055", "请求超时"),
  UNKNOWN_ERROR("WEB.0099", "系统开小差了，请联系管理员");

  private final String code;
  private final String message;

  WebError(String code, String message) {
    this.code = code;
    this.message = message;
  }

  @Override
  public String code() {
    return this.code;
  }

  @Override
  public String message() {
    return this.message;
  }
}
