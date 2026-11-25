package com.alpha.core.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class PageRequestTest {

  @Test
  void ofAndDefaultsProduceExpectedValues() {
    assertThat(PageRequest.of(3, 50)).isEqualTo(new PageRequest(3, 50));
    assertThat(PageRequest.defaults())
        .isEqualTo(new PageRequest(PageRequest.DEFAULT_PAGE, PageRequest.DEFAULT_SIZE));
  }

  @Test
  void offsetConvertsPageAndSizeToDatabaseOffset() {
    assertThat(PageRequest.of(1, 20).offset()).isZero();
    assertThat(PageRequest.of(2, 20).offset()).isEqualTo(20);
    assertThat(PageRequest.of(3, 200).offset()).isEqualTo(400);
  }

  @Test
  void pageMustBePositive() {
    assertThatIllegalArgumentException().isThrownBy(() -> new PageRequest(0, 20));
    assertThatIllegalArgumentException().isThrownBy(() -> new PageRequest(-1, 20));
  }

  @Test
  void sizeMustBeWithinBounds() {
    assertThatIllegalArgumentException().isThrownBy(() -> new PageRequest(1, 0));
    assertThatIllegalArgumentException().isThrownBy(() -> new PageRequest(1, PageRequest.MAX_SIZE + 1));
    assertThat(new PageRequest(1, PageRequest.MAX_SIZE).size()).isEqualTo(200);
  }
}
