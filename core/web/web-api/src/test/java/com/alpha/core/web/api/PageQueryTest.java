package com.alpha.core.web.api;

import com.alpha.core.page.PageQuery;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class PageQueryTest {

  @Test
  void ofAndDefaultsProduceExpectedValues() {
    assertThat(PageQuery.of(3, 50)).isEqualTo(new PageQuery(3, 50));
    assertThat(PageQuery.defaults())
        .isEqualTo(new PageQuery(PageQuery.DEFAULT_PAGE, PageQuery.DEFAULT_SIZE));
  }

  @Test
  void offsetConvertsPageAndSizeToDatabaseOffset() {
    assertThat(PageQuery.of(1, 20).offset()).isZero();
    assertThat(PageQuery.of(2, 20).offset()).isEqualTo(20);
    assertThat(PageQuery.of(3, 200).offset()).isEqualTo(400);
  }

  @Test
  void pageMustBePositive() {
    assertThatIllegalArgumentException().isThrownBy(() -> new PageQuery(0, 20));
    assertThatIllegalArgumentException().isThrownBy(() -> new PageQuery(-1, 20));
  }

  @Test
  void sizeMustBeWithinBounds() {
    assertThatIllegalArgumentException().isThrownBy(() -> new PageQuery(1, 0));
    assertThatIllegalArgumentException().isThrownBy(() -> new PageQuery(1, PageQuery.MAX_SIZE + 1));
    assertThat(new PageQuery(1, PageQuery.MAX_SIZE).size()).isEqualTo(200);
  }
}
