package com.alpha.core.identifier.api;

/**
 * IdAlgorithm
 *
 * @author <a href="mailto: admin@panoshu.top">panoshu</a>
 * @since 2026/11/24 22:09
 */
public enum IdAlgorithm {

  /**
   * 号段模式（Segment / Auto-Increment）。
   * 基于数据库号段生成递增数字，支持格式化模板。
   */
  SEGMENT,

  /**
   * 雪花算法（Snowflake）。
   * 基于时间戳 + 机器 ID + 序列号，生成 Long 型唯一 ID。
   */
  SNOWFLAKE,

  /**
   * ULID（Universally Unique Lexicographically Sortable Identifier）。
   * 26 位字符，含时间戳，可排序，不依赖中心节点。
   */
  ULID,

  /**
   * UUID v7。
   * 基于时间戳的 UUID，兼容 UUID 标准，按时间排序，数据库索引友好。
   */
  UUID_V7
}
