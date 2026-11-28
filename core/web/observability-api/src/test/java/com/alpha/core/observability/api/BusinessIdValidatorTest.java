package com.alpha.core.observability.api;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("BusinessIdValidator 协议规范与白名单校验测试")
class BusinessIdValidatorTest {

  @Nested
  @DisplayName("合法 BusinessId 校验")
  class ValidCases {

    @ParameterizedTest
    @ValueSource(
        strings = {
            "1",
            "A",
            "BUS202611280001",
            "batch_2026-11-28.01",
            "UPPER_lower-123.456"
        })
    @DisplayName("应允许字母、数字、下划线、连字符和点号")
    void shouldAcceptValidBusinessIds(String validId) {
      assertThat(BusinessIdValidator.isValid(validId)).isTrue();
      assertThat(BusinessIdValidator.requireValid(validId)).isEqualTo(validId);
    }

    @Test
    @DisplayName("应允许恰好 64 位最大长度边界值")
    void shouldAcceptMaxLength64() {
      String maxLenId = "B".repeat(64);
      assertThat(BusinessIdValidator.isValid(maxLenId)).isTrue();
      assertThat(BusinessIdValidator.requireValid(maxLenId)).isEqualTo(maxLenId);
    }
  }

  @Nested
  @DisplayName("非法 BusinessId 拦截")
  class InvalidCases {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(
        strings = {
            "   ",
            "BUS 001", // 包含空格
            "BUS\n001", // 换行符（防日志注入）
            "BUS\r001", // 回车符（防日志注入）
            "BUS\t001", // 制表符
            "BUS/001", // 斜杠
            "BUS;key=val", // 分号（防 W3C Baggage 属性走私）
            "BUS,other=1", // 逗号（防 W3C Baggage 多成员走私）
            "中文业务号" // 非 ASCII 字符
        })
    @DisplayName("应拒绝空值、空白符、控制字符及特殊符号")
    void shouldRejectInvalidCharacters(String invalidId) {
      assertThat(BusinessIdValidator.isValid(invalidId)).isFalse();
      assertThatThrownBy(() -> BusinessIdValidator.requireValid(invalidId))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("非法 businessId");
    }

    @Test
    @DisplayName("应拒绝超过 64 位的超长字符串")
    void shouldRejectExceedingMaxLength() {
      String tooLong = "A".repeat(65);
      assertThat(BusinessIdValidator.isValid(tooLong)).isFalse();
      assertThatThrownBy(() -> BusinessIdValidator.requireValid(tooLong))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }
}
