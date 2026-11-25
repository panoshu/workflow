package com.alpha.core.identifier.api;

import java.lang.annotation.*;

/**
 * Declares the immutable generation rule of a strongly-typed ID.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface IdDefinition {
  IdAlgorithm algorithm();

  /**
   * Required for SEGMENT; ignored by ULID and UUID_V7.
   */
  String namespace() default "";

  /**
   * Required for SEGMENT; should be a stable, low-cardinality key.
   */
  String businessKey() default "";

  /**
   * Final String format. Tokens: %s sequence, %n logical name, %p call prefix, %d date.
   */
  String format() default "";

  /**
   * Physical sequence key template. Tokens: %n logical name, %p prefix, %d date.
   */
  String sequenceKeyFormat() default "";

  /**
   * Date pattern used by %d. Defaults to yyyyMMdd.
   */
  String datePattern() default "yyyyMMdd";

  /**
   * Left-pad the sequence token to this width; 0 means no padding.
   */
  int sequenceLength() default 0;
}
