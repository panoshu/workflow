package com.alpha.core.types;

/**
 * 标识符根契约。
 *
 * <p>只暴露标识符值的读取能力，不规定生成方式、字符串格式、序列化格式，
 * 也不提供通用基类和默认 equals/hashCode 实现。具体 ID 类型（如 PlanId）
 * 优先用 record 实现，并自行负责值的合法性校验。
 *
 * @param <T> 底层值的类型
 */
public interface Identifier<T> {

  T value();
}
