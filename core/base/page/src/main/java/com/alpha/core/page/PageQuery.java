package com.alpha.core.page;

/**
 * API 分页请求参数。
 *
 * @param page 当前页码，从 1 开始
 * @param size 每页记录数
 */
public record PageQuery(
    int page,
    int size
) {

  public static final int DEFAULT_PAGE = 1;
  public static final int DEFAULT_SIZE = 20;
  public static final int MAX_SIZE = 200;

  public PageQuery {
    if (page < 1) {
      throw new IllegalArgumentException("page must be greater than 0");
    }

    if (size < 1 || size > MAX_SIZE) {
      throw new IllegalArgumentException(
          "size must be between 1 and " + MAX_SIZE
      );
    }
  }

  public static PageQuery of(int page, int size) {
    return new PageQuery(page, size);
  }

  public static PageQuery defaults() {
    return new PageQuery(DEFAULT_PAGE, DEFAULT_SIZE);
  }

  /**
   * 转换为数据库分页常用的 offset。
   */
  public long offset() {
    return (long) (page - 1) * size;
  }
}
