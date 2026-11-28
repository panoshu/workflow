package com.alpha.core.exception;

import java.util.Objects;

/**
 * 字段级校验违规明细（纯 Java 值对象，供异常体系与 API 响应共用）
 *
 * @param field   字段名称，建议使用前端能够识别的字段路径
 * @param code    字段错误码
 * @param message 面向用户的错误提示
 */
public record FieldViolation(
    String field,
    String code,
    String message
) {

  public FieldViolation {
    Objects.requireNonNull(field, "field must not be null");
    Objects.requireNonNull(code, "code must not be null");
    Objects.requireNonNull(message, "message must not be null");

    if (field.isBlank()) {
      throw new IllegalArgumentException("field must not be blank");
    }
    if (code.isBlank()) {
      throw new IllegalArgumentException("code must not be blank");
    }
  }
}
