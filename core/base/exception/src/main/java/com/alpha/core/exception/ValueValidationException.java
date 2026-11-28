package com.alpha.core.exception;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 纯 Java 领域值对象 / 分页原语自校验异常（零框架依赖）。
 * <p>
 * 用于 record 紧凑构造器或领域方法的不变式校验，携带结构化的字段名与错误码，
 * 便于接入层统一映射为 {@code ApiResult.details}。
 */
public class ValueValidationException extends IllegalArgumentException {

  private final List<FieldViolation> violations;

  public ValueValidationException(String field, String code, String message) {
    this(List.of(new FieldViolation(field, code, message)));
  }

  public ValueValidationException(List<FieldViolation> violations) {
    super(formatMessage(violations));
    if (violations == null || violations.isEmpty()) {
      throw new IllegalArgumentException("violations must not be empty");
    }
    this.violations = List.copyOf(violations);
  }

  private static String formatMessage(List<FieldViolation> violations) {
    if (violations == null || violations.isEmpty()) {
      return "参数校验失败";
    }
    return violations.stream()
        .map(v -> v.field() + " " + v.message())
        .collect(Collectors.joining("; "));
  }

  public List<FieldViolation> getViolations() {
    return violations;
  }
}
