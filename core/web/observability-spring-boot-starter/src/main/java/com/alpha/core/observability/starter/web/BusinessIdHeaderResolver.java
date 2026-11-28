package com.alpha.core.observability.starter.web;

import com.alpha.core.observability.api.BusinessIdValidator;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * HTTP 入站 BusinessId 解析与安全校验器。
 */

@RequiredArgsConstructor
public class BusinessIdHeaderResolver {

  private static final String W3C_BAGGAGE_HEADER = "baggage";

  private final String headerName;

  /**
   * 解析并校验入站请求中的 BusinessId。
   *
   * @return 合法的 BusinessId；若请求未携带相关 Header 则返回 {@code null}
   * @throws IllegalArgumentException 当 Header 存在但为空、重复、格式非法或与 W3C baggage 冲突时抛出
   */
  public String resolve(HttpServletRequest request) {
    String customHeaderVal = extractSingleCustomHeader(request);
    String baggageVal = extractBaggageBusinessId(request);

    if (customHeaderVal == null && baggageVal == null) {
      return null;
    }

    if (customHeaderVal != null) {
      BusinessIdValidator.requireValid(customHeaderVal);
    }
    if (baggageVal != null) {
      BusinessIdValidator.requireValid(baggageVal);
    }

    // 防止外部同时传入 X-Business-Id 与 W3C baggage 且值不一致
    if (customHeaderVal != null && baggageVal != null && !customHeaderVal.equals(baggageVal)) {
      throw new IllegalArgumentException(
          "请求头 " + headerName + " 与 baggage 中的 business-id 不一致");
    }

    return customHeaderVal != null ? customHeaderVal : baggageVal;
  }

  private String extractSingleCustomHeader(HttpServletRequest request) {
    Enumeration<String> headers = request.getHeaders(headerName);
    if (headers == null || !headers.hasMoreElements()) {
      return null;
    }
    List<String> values = Collections.list(headers);
    if (values.size() > 1) {
      throw new IllegalArgumentException("请求头 " + headerName + " 不允许重复出现");
    }
    String raw = values.getFirst();
    if (!StringUtils.hasText(raw)) {
      throw new IllegalArgumentException("请求头 " + headerName + " 不能为空");
    }
    return raw.trim();
  }

  private String extractBaggageBusinessId(HttpServletRequest request) {
    Enumeration<String> baggageHeaders = request.getHeaders(W3C_BAGGAGE_HEADER);
    if (baggageHeaders == null) {
      return null;
    }
    String found = null;
    while (baggageHeaders.hasMoreElements()) {
      String header = baggageHeaders.nextElement();
      if (!StringUtils.hasText(header)) {
        continue;
      }
      for (String member : header.split(",")) {
        String trimmed = member.trim();
        int eqIdx = trimmed.indexOf('=');
        if (eqIdx <= 0) {
          continue;
        }
        String key = trimmed.substring(0, eqIdx).trim();
        if (BusinessIdValidator.BAGGAGE_KEY.equals(key)) {
          String rawVal = trimmed.substring(eqIdx + 1).trim();
          // W3C Baggage 允许附带分号属性，如 business-id=BUS001;property=val
          int semiIdx = rawVal.indexOf(';');
          if (semiIdx >= 0) {
            rawVal = rawVal.substring(0, semiIdx).trim();
          }
          String decoded = URLDecoder.decode(rawVal, StandardCharsets.UTF_8);
          if (found != null && !found.equals(decoded)) {
            throw new IllegalArgumentException("baggage 中存在多个冲突的 business-id");
          }
          found = decoded;
        }
      }
    }
    return found;
  }
}
