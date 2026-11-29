package com.alpha.core.observability.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface WithBusinessId {

  /**
   * SpEL 表达式，支持返回 {@link com.alpha.core.types.Identifier} 或 {@link String}。
   * 支持入参变量（如 "#cmd.applyId"）或返回值变量（如 "#result"、"#result.id"）。
   */
  String value();

  /**
   * 作用范围：
   * - METHOD（默认）：仅在当前方法执行期间有效，退出方法自动恢复外层上下文（适合 MQ 消费、批量子项方法）。
   * - REQUEST：绑定到当前 HTTP 请求的整个剩余生命周期，随请求结束自动清理（适合创建主业务 ID 的方法）。
   */
  ScopeMode mode() default ScopeMode.METHOD;

  /**
   * 当解析出的业务 ID 为 null 时是否直接跳过（false 时若为空会抛出校验异常）。
   */
  boolean ignoreNull() default false;

  enum ScopeMode {
    METHOD,
    REQUEST
  }
}
