package com.alpha.core.web.api;

import com.alpha.core.exception.ErrorDefinition;
import com.alpha.core.exception.FieldViolation;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * HTTP API 统一响应结构。
 *
 * <p>错误码约束：成功码与成功话术唯一来源是 {@link WebError#SUCCESS}；失败响应只接受
 * {@link ErrorDefinition}（WebError 或各业务模块的错误枚举），调用方不能再随手拼 code 字符串。
 * message 仍可自定义（如参数校验的具体提示），但错误码必须出自某个错误定义。
 *
 * <p>不变式（由构造器保证）：
 * <ul>
 *   <li>isSuccess == true 当且仅当 code == {@link #SUCCESS_CODE}；</li>
 *   <li>失败响应的 data 必须为 null。</li>
 * </ul> * @param isSuccess   是否成功
 *
 * @param code      结果编码
 * @param message   面向用户的提示信息
 * @param data      成功响应的数据，失败时必须为 null
 * @param details   字段级错误明细，无明细时为空列表
 * @param traceId   分布式追踪 ID，允许为 null
 * @param timestamp 响应时间
 * @param <T>       响应数据类型
 */
public record ApiResult<T>(
    boolean isSuccess,
    String code,
    String message,
    T data,
    List<FieldViolation> details,
    String traceId,
    Instant timestamp
) {

  public static final String SUCCESS_CODE = WebError.SUCCESS.code();

  public ApiResult {
    Objects.requireNonNull(code, "code must not be null");
    Objects.requireNonNull(timestamp, "timestamp must not be null");

    message = message == null ? "" : message;
    details = details == null ? List.of() : details.stream().filter(Objects::nonNull).toList();

    if (isSuccess != SUCCESS_CODE.equals(code)) {
      throw new IllegalArgumentException(
          "isSuccess=" + isSuccess + " conflicts with code=" + code
              + " (isSuccess must use " + SUCCESS_CODE + ", failure must not)");
    }
    if (!isSuccess && data != null) {
      throw new IllegalArgumentException("failed response must not carry data");
    }
  }

  public static ApiResult<Void> success() {
    return success(null, null);
  }

  public static <T> ApiResult<T> success(T data) {
    return success(data, null);
  }

  public static <T> ApiResult<T> success(T data, String traceId) {
    return new ApiResult<>(
        true,
        WebError.SUCCESS.code(), WebError.SUCCESS.message(),
        data,
        List.of(),
        traceId,
        Instant.now()
    );
  }

  public static <T> ApiResult<T> failure(ErrorDefinition error) {
    return failure(error, null, List.of(), null);
  }

  /**
   * 错误码取自错误定义，话术自定义（如 BaseException#displayMessage()）
   */
  public static <T> ApiResult<T> failure(ErrorDefinition error, String message) {
    return failure(error, message, List.of(), null);
  }

  public static <T> ApiResult<T> failure(ErrorDefinition error, List<FieldViolation> details) {
    return failure(error, null, details, null);
  }

  public static <T> ApiResult<T> failure(ErrorDefinition error, String message, List<FieldViolation> details, String traceId) {
    Objects.requireNonNull(error, "error must not be null");
    return new ApiResult<>(
        false, error.code(), message != null ? message : error.message(), null, details, traceId, Instant.now());
  }

  /**
   * 返回带 traceId 的副本（record 不可变）。
   */
  public ApiResult<T> withTraceId(String traceId) {
    return new ApiResult<>(isSuccess, code, message, data, details, traceId, timestamp);
  }

  /**
   * 拆箱提取非空业务数据：若调用失败或 data 为 null，统一抛出异常。
   */
  public T requireData() {
    if (!isSuccess) {
      throw new IllegalStateException("远程调用失败 [" + code + "]: " + message);
    }
    if (data == null) {
      throw new IllegalStateException("远程调用成功但返回数据为空 [" + code + "]");
    }
    return data;
  }

  /**
   * 拆箱提取数据（允许成功时 data 为 null 的场景，如删除/更新接口）。
   */
  public Optional<T> findData() {
    if (!isSuccess) {
      throw new IllegalStateException("远程调用失败 [" + code + "]: " + message);
    }
    return Optional.ofNullable(data);
  }

  /**
   * 失败时回退默认值，不抛异常（适合非核心查询降级）。
   */
  public T orElse(T fallback) {
    return isSuccess && data != null ? data : fallback;
  }
}
