package com.alpha.core.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class FieldErrorTest {

  @Test
  void holdsFieldCodeAndMessage() {
    FieldError fieldError = new FieldError("order.name", "NAME_BLANK", "名称不能为空");
    assertThat(fieldError.field()).isEqualTo("order.name");
    assertThat(fieldError.code()).isEqualTo("NAME_BLANK");
    assertThat(fieldError.message()).isEqualTo("名称不能为空");
  }

  @Test
  void nullValuesAreRejected() {
    assertThatNullPointerException().isThrownBy(() -> new FieldError(null, "X", "m"));
    assertThatNullPointerException().isThrownBy(() -> new FieldError("f", null, "m"));
    assertThatNullPointerException().isThrownBy(() -> new FieldError("f", "X", null));
  }

  @Test
  void blankFieldOrCodeIsRejected() {
    assertThatIllegalArgumentException().isThrownBy(() -> new FieldError(" ", "X", "m"));
    assertThatIllegalArgumentException().isThrownBy(() -> new FieldError("f", " ", "m"));
  }
}
