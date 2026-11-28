package com.alpha.core.observability.api;

import java.util.regex.Pattern;

/**
 * 业务 ID 协议常量与格式校验规范。
 */
public final class BusinessIdValidator {

  /**
   * 外部 HTTP 请求/响应头名称
   */
  public static final String HEADER_NAME = "X-Business-Id";

  /**
   * OpenTelemetry W3C Baggage 字段名
   */
  public static final String BAGGAGE_KEY = "business-id";

  /**
   * SLF4J MDC 日志变量名
   */
  public static final String MDC_KEY = "businessId";

  /**
   * OpenTelemetry Span 属性名
   */
  public static final String SPAN_ATTRIBUTE_KEY = "business.id";

  /**
   * 最大长度限制
   */
  public static final int MAX_LENGTH = 64;

  /**
   * 字符集白名单：仅允许字母、数字、下划线、连字符、点号，杜绝换行符与控制字符注入
   */
  private static final Pattern VALID_PATTERN = Pattern.compile("^[a-zA-Z0-9._-]{1,64}$");

  private BusinessIdValidator() {
  }

  /**
   * 判断字符串是否为合法的 BusinessId。
   */
  public static boolean isValid(String businessId) {
    return businessId != null
        && !businessId.isEmpty()
        && businessId.length() <= MAX_LENGTH
        && VALID_PATTERN.matcher(businessId).matches();
  }

  /**
   * 校验并返回合法的 BusinessId，非法时抛出 {@link IllegalArgumentException}。
   */
  public static String requireValid(String businessId) {
    if (!isValid(businessId)) {
      throw new IllegalArgumentException(
          "非法 businessId: 必须为 1~64 位字母、数字、下划线、连字符或点号");
    }
    return businessId;
  }
}
