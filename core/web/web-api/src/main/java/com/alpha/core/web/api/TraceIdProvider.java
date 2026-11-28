package com.alpha.core.web.api;

/**
 * 当前请求的链路追踪 ID 提供者。
 */
@FunctionalInterface
public interface TraceIdProvider {

  /**
   * 获取当前 Trace ID。
   *
   * @return Trace ID；不存在有效 Trace Context 时返回 null
   */
  String currentTraceId();
}
