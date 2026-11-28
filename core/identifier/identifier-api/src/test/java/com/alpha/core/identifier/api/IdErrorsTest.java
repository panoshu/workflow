package com.alpha.core.identifier.api;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 错误码契约：全局唯一、格式稳定、话术可用。
 */
class IdErrorsTest {

  @Test
  void errorCodesAreUniqueAndWellFormed() {
    Set<String> codes = new HashSet<>();
    for (IdErrors error : IdErrors.values()) {
      assertThat(codes.add(error.code())).as("重复错误码 %s", error.code()).isTrue();
      assertThat(error.code()).matches("SHARED\\.ID\\.\\d{4}");
    }
    assertThat(codes).hasSize(IdErrors.values().length);
  }

  @Test
  void messagesAndErrorInfoFollowTheDefinitionContract() {
    for (IdErrors error : IdErrors.values()) {
      assertThat(error.message()).isNotBlank();
      assertThat(error.errorInfo()).isEqualTo("[" + error.code() + "] " + error.message());
    }

    assertThat(IdErrors.ID_GEN_ERROR.code()).isEqualTo("SHARED.ID.0001");
    assertThat(IdErrors.ID_GEN_ERROR.message()).isEqualTo("ID生成异常");
    assertThat(IdErrors.ID_FORMAT_ERROR.code()).isEqualTo("SHARED.ID.0004");
    assertThat(IdErrors.ID_TYPE_ERROR.code()).isEqualTo("SHARED.ID.0006");
    assertThat(IdErrors.ID_STRATEGY_MISSING.code()).isEqualTo("SHARED.ID.0008");
  }
}
