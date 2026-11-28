package com.alpha.core.identifier.api;

import com.alpha.core.exception.SystemException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * IdGenerationException 对 SystemException 语义的沿用：错误码、脱敏展示、cause 与上下文。
 */
class IdGenerationExceptionTest {

  @Test
  void carriesStableCodeAndStandardDisplayMessage() {
    IdGenerationException exception = new IdGenerationException(IdErrors.ID_CONFIG_ERROR);

    assertThat(exception).isInstanceOf(SystemException.class);
    assertThat(exception.errorDefinition()).isSameAs(IdErrors.ID_CONFIG_ERROR);
    assertThat(exception.code()).isEqualTo("SHARED.ID.0002");
    assertThat(exception.displayMessage()).isEqualTo("ID规则配置错误");
    assertThat(exception.getMessage()).contains("[SHARED.ID.0002] ID规则配置错误");
  }

  @Test
  void keepsCauseAndLogContext() {
    Throwable cause = new IllegalStateException("db down");
    IdGenerationException exception =
        new IdGenerationException(IdErrors.ID_INSTANTIATION_ERROR, cause);

    assertThat(exception.getCause()).isSameAs(cause);
    exception.withContext("bizType", "ORDER").withLogDetail("ctor failed");

    assertThat(exception.getLogContext()).containsEntry("bizType", "ORDER");
    assertThat(exception.logMessage())
        .contains("SHARED.ID.0007")
        .contains("ctor failed")
        .contains("bizType=ORDER");
  }

  @Test
  void userDetailIsNotExposedByDisplayMessage() {
    IdGenerationException exception = new IdGenerationException(IdErrors.ID_GEN_ERROR);
    exception.withUserDetail("jdbc:mysql://internal/db");

    assertThat(exception.displayMessage()).isEqualTo("ID生成异常");
    assertThat(exception.logMessage()).doesNotContain("jdbc:mysql");
  }

  @Test
  void nullErrorDefinitionIsRejected() {
    assertThatNullPointerException().isThrownBy(() -> new IdGenerationException(null));
  }
}
