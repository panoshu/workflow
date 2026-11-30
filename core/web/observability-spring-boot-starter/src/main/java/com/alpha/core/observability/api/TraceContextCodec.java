package com.alpha.core.observability.api;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.context.propagation.TextMapSetter;
import lombok.NonNull;

import java.util.HashMap;
import java.util.Map;

/**
 * OpenTelemetry W3C TraceContext 编解码工具，用于跨数据库、消息队列等异步边界传递追踪上下文。
 */
public final class TraceContextCodec {

  public static final String TRACE_PARENT_HEADER = "traceparent";

  private static final TextMapSetter<Map<String, String>> MAP_SETTER =
      (carrier, key, value) -> {
        if (carrier != null) {
          carrier.put(key, value);
        }
      };

  private static final TextMapGetter<Map<String, String>> MAP_GETTER =
      new TextMapGetter<>() {
        @Override
        public Iterable<String> keys(@NonNull Map<String, String> carrier) {
          return carrier.keySet();
        }

        @Override
        public String get(Map<String, String> carrier, @NonNull String key) {
          return carrier != null ? carrier.get(key) : null;
        }
      };

  private TraceContextCodec() {
  }

  /**
   * 将当前 Context 编码为传播载体（包含 traceparent、tracestate、baggage 等已注册传播头）。
   */
  public static Map<String, String> inject() {
    Map<String, String> carrier = new HashMap<>(4);
    GlobalOpenTelemetry.getPropagators()
        .getTextMapPropagator()
        .inject(Context.current(), carrier, MAP_SETTER);
    return carrier;
  }

  /**
   * 便捷方法：直接捕获当前线程活跃 Span 的 W3C traceparent 字符串。
   */
  public static String injectTraceParent() {
    return inject().get(TRACE_PARENT_HEADER);
  }

  /**
   * 从 Map 传播载体提取 Context（以 Root Context 为基底，避免意外继承当前线程残留上下文）。
   */
  public static Context extract(Map<String, String> carrier) {
    if (carrier == null || carrier.isEmpty()) {
      return Context.root();
    }
    return GlobalOpenTelemetry.getPropagators()
        .getTextMapPropagator()
        .extract(Context.root(), carrier, MAP_GETTER);
  }

  /**
   * 便捷方法：直接从单字段 traceparent 字符串还原 Context。
   */
  public static Context extractFromTraceParent(String traceParent) {
    if (traceParent == null || traceParent.isBlank()) {
      return Context.root();
    }
    return extract(Map.of(TRACE_PARENT_HEADER, traceParent));
  }

  /**
   * 通用载体提取（适用于 MessageExt、HttpHeaders 等自定义载体适配器）。
   */
  public static <C> Context extract(C carrier, TextMapGetter<C> getter) {
    if (carrier == null) {
      return Context.root();
    }
    return GlobalOpenTelemetry.getPropagators()
        .getTextMapPropagator()
        .extract(Context.root(), carrier, getter);
  }
}
