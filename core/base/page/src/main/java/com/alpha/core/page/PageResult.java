package com.alpha.core.page;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * API 分页响应。
 *
 * @param <T> 数据类型
 */
public record PageResult<T>(
    List<T> records,
    long total,
    int page,
    int size
) {

  public PageResult {
    records = records == null ? List.of() : List.copyOf(records);

    if (total < 0) {
      throw new IllegalArgumentException("total must not be negative");
    }

    if (page < 1) {
      throw new IllegalArgumentException("page must be greater than 0");
    }

    if (size < 1) {
      throw new IllegalArgumentException("size must be greater than 0");
    }
  }

  public static <T> PageResult<T> of(
      List<T> records,
      long total,
      PageQuery request
  ) {
    Objects.requireNonNull(request, "request must not be null");

    return new PageResult<>(
        records,
        total,
        request.page(),
        request.size()
    );
  }

  public static <T> PageResult<T> empty(PageQuery request) {
    return of(List.of(), 0, request);
  }

  public static <T> PageResult<T> empty() {
    return empty(PageQuery.defaults());
  }

  public <U> PageResult<U> map(Function<? super T, ? extends U> converter) {
    Objects.requireNonNull(converter, "converter must not be null");
    List<U> mapped = records.stream().<U>map(converter).toList();
    return new PageResult<>(mapped, total, page, size);
  }

  public long totalPages() {
    return total == 0 ? 0 : (total - 1) / size + 1;
  }

  public boolean hasNext() {
    return page < totalPages();
  }

  public boolean hasPrevious() {
    return page > 1;
  }

  public boolean isEmpty() {
    return records.isEmpty();
  }
}
