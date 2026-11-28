package com.alpha.core.page;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PagePrimitiveTest {

  @Test
  @DisplayName("PageQuery 合法构造与 offset 计算")
  void shouldCalculateOffsetCorrectly() {
    PageQuery firstPage = PageQuery.of(1, 20);
    assertEquals(0L, firstPage.offset());

    PageQuery thirdPage = PageQuery.of(3, 15);
    assertEquals(30L, thirdPage.offset());

    PageQuery defaults = PageQuery.defaults();
    assertEquals(1, defaults.page());
    assertEquals(20, defaults.size());
  }

  @Test
  @DisplayName("PageQuery 非法参数应抛出 IllegalArgumentException")
  void shouldThrowIllegalArgumentExceptionWhenPageQueryInvalid() {
    IllegalArgumentException pageEx = assertThrows(
        IllegalArgumentException.class,
        () -> PageQuery.of(0, 20)
    );
    assertEquals("page must be greater than 0", pageEx.getMessage());

    assertThrows(IllegalArgumentException.class, () -> PageQuery.of(1, 0));
    assertThrows(IllegalArgumentException.class, () -> PageQuery.of(1, PageQuery.MAX_SIZE + 1));
  }

  @Test
  @DisplayName("PageResult 分页派生属性与边界计算")
  void shouldCalculatePageMetadataCorrectly() {
    PageQuery query = PageQuery.of(1, 10);

    // 刚好整除边界：20 条 / 每页 10 条 = 2 页
    PageResult<String> exactPage = PageResult.of(List.of("a", "b"), 20L, query);
    assertEquals(2L, exactPage.totalPages());
    assertTrue(exactPage.hasNext());
    assertFalse(exactPage.hasPrevious());

    // 最后一页
    PageResult<String> lastPage = PageResult.of(List.of("c"), 21L, PageQuery.of(3, 10));
    assertEquals(3L, lastPage.totalPages());
    assertFalse(lastPage.hasNext());
    assertTrue(lastPage.hasPrevious());

    // 空结果
    PageResult<String> empty = PageResult.empty(query);
    assertEquals(0L, empty.totalPages());
    assertTrue(empty.records().isEmpty());
    assertFalse(empty.hasNext());
  }

  @Test
  @DisplayName("PageResult.map 应转换元素类型并完整保留分页元数据")
  void shouldMapRecordsAndPreserveMetadata() {
    PageResult<Integer> source = PageResult.of(List.of(1, 2, 3), 50L, PageQuery.of(2, 10));

    PageResult<String> mapped = source.map(n -> "Item-" + n);

    assertEquals(List.of("Item-1", "Item-2", "Item-3"), mapped.records());
    assertEquals(50L, mapped.total());
    assertEquals(2, mapped.page());
    assertEquals(10, mapped.size());
  }

  @Test
  @DisplayName("PageResult 非法参数应抛出 IllegalArgumentException")
  void shouldThrowIllegalArgumentExceptionWhenPageResultInvalid() {
    assertThrows(IllegalArgumentException.class, () -> new PageResult<>(List.of(), -1L, 1, 10));
    assertThrows(IllegalArgumentException.class, () -> new PageResult<>(List.of(), 0L, 0, 10));
    assertThrows(IllegalArgumentException.class, () -> new PageResult<>(List.of(), 0L, 1, 0));
  }
}
