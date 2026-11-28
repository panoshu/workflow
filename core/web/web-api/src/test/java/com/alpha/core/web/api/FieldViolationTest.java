package com.alpha.core.web.api;

import com.alpha.core.exception.FieldViolation;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class FieldViolationTest {

  @Test
  void holdsFieldCodeAndMessage() {
    FieldViolation fieldViolation = new FieldViolation("order.name", "NAME_BLANK", "名称不能为空");
    assertThat(fieldViolation.field()).isEqualTo("order.name");
    assertThat(fieldViolation.code()).isEqualTo("NAME_BLANK");
    assertThat(fieldViolation.message()).isEqualTo("名称不能为空");
  }

  @Test
  void nullValuesAreRejected() {
    assertThatNullPointerException().isThrownBy(() -> new FieldViolation(null, "X", "m"));
    assertThatNullPointerException().isThrownBy(() -> new FieldViolation("f", null, "m"));
    assertThatNullPointerException().isThrownBy(() -> new FieldViolation("f", "X", null));
  }

  @Test
  void blankFieldOrCodeIsRejected() {
    assertThatIllegalArgumentException().isThrownBy(() -> new FieldViolation(" ", "X", "m"));
    assertThatIllegalArgumentException().isThrownBy(() -> new FieldViolation("f", " ", "m"));
  }
}
