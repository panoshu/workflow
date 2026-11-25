package com.alpha.core.web;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class PageResultTest {

  @Test
  void ofDerivesPageAndSizeFromRequest() {
    PageResult<String> result = PageResult.of(List.of("a", "b"), 10, PageRequest.of(2, 5));
    assertThat(result.records()).containsExactly("a", "b");
    assertThat(result.total()).isEqualTo(10);
    assertThat(result.page()).isEqualTo(2);
    assertThat(result.size()).isEqualTo(5);
  }

  @Test
  void nullRecordsBecomeEmptyAndSourceMutationsAreInvisible() {
    assertThat(PageResult.<String>of(null, 0, PageRequest.of(1, 5)).records()).isEmpty();

    List<String> mutable = new ArrayList<>(List.of("a"));
    PageResult<String> result = PageResult.of(mutable, 1, PageRequest.of(1, 5));
    mutable.add("b");
    assertThat(result.records()).containsExactly("a");
  }

  @Test
  void invalidTotalsOrPagingAreRejected() {
    assertThatIllegalArgumentException().isThrownBy(
        () -> new PageResult<>(List.of(), -1, 1, 5));
    assertThatIllegalArgumentException().isThrownBy(
        () -> new PageResult<>(List.of(), 0, 0, 5));
    assertThatIllegalArgumentException().isThrownBy(
        () -> new PageResult<>(List.of(), 0, 1, 0));
    assertThatNullPointerException().isThrownBy(() -> PageResult.of(List.of(), 0, null));
  }

  @Test
  void totalPagesCoversPartialLastPage() {
    assertThat(PageResult.of(List.of(), 0, PageRequest.of(1, 5)).totalPages()).isZero();
    assertThat(PageResult.of(List.of("a"), 1, PageRequest.of(1, 5)).totalPages()).isEqualTo(1);
    assertThat(PageResult.of(List.of("a"), 5, PageRequest.of(1, 2)).totalPages()).isEqualTo(3);
    assertThat(PageResult.of(List.of("a"), 6, PageRequest.of(1, 2)).totalPages()).isEqualTo(3);
  }

  @Test
  void hasNextAndHasPreviousFollowPagePosition() {
    PageResult<String> first = PageResult.of(List.of("a"), 10, PageRequest.of(1, 5));
    assertThat(first.hasNext()).isTrue();
    assertThat(first.hasPrevious()).isFalse();

    PageResult<String> last = PageResult.of(List.of("a"), 10, PageRequest.of(2, 5));
    assertThat(last.hasNext()).isFalse();
    assertThat(last.hasPrevious()).isTrue();
  }
}
