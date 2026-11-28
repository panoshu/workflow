package com.alpha.core.identifier.api;

import java.lang.annotation.*;

/**
 * Declares the generation rule for a strongly-typed ID value object.
 *
 * <p>Annotate a concrete type that directly implements
 * {@code Identifier<String>} or {@code Identifier<Long>}. The type must expose
 * a one-argument constructor (a one-component record is recommended) whose
 * parameter type matches the {@code Identifier} value type.
 *
 * <p>The {@link #algorithm()} selects the strategy. The remaining attributes
 * are SEGMENT-specific; ULID and UUID_V7 declarations should leave them at
 * their defaults.
 *
 * <h2>ULID and UUIDv7</h2>
 * <pre>{@code
 * @IdDefinition(algorithm = IdAlgorithm.ULID)
 * public record OrderId(String value) implements Identifier<String> {}
 *
 * @IdDefinition(algorithm = IdAlgorithm.UUID_V7)
 * public record RequestId(String value) implements Identifier<String> {}
 * }</pre>
 *
 * <h2>SEGMENT String ID</h2>
 * <pre>{@code
 * @IdDefinition(
 *     algorithm = IdAlgorithm.SEGMENT,
 *     namespace = "annuity",
 *     businessKey = "order",
 *     format = "ORD-%d-%p-%s",
 *     sequenceKeyFormat = "annuity:order:%d",
 *     datePattern = "yyyyMMdd",
 *     sequenceLength = 8
 * )
 * public record OrderNo(String value) implements Identifier<String> {}
 *
 * // IdGenerator.nextId(OrderNo.class, "BJ") could produce:
 * // ORD-20261128-BJ-00000001
 * }</pre>
 *
 * <h2>SEGMENT Long ID</h2>
 * <pre>{@code
 * @IdDefinition(
 *     algorithm = IdAlgorithm.SEGMENT,
 *     namespace = "annuity",
 *     businessKey = "internal-order"
 * )
 * public record OrderPk(Long value) implements Identifier<Long> {}
 *
 * // IdGenerator.nextId(OrderPk.class) returns the next numeric value wrapped
 * // as OrderPk. String formatting attributes do not affect Long output.
 * }</pre>
 *
 * <h2>SEGMENT template tokens</h2>
 * <ul>
 *   <li>{@code %s}: generated sequence; required in a non-blank {@link #format()}.</li>
 *   <li>{@code %n}: logical name, expanded as {@code namespace_businessKey}.</li>
 *   <li>{@code %p}: optional call-time prefix supplied to
 *       {@code IdGenerator.nextId(idClass, prefix)}; null becomes an empty string.</li>
 *   <li>{@code %d}: current date/time formatted with {@link #datePattern()}.</li>
 * </ul>
 *
 * <p>{@link #format()} controls the returned String ID and defaults to
 * {@code %s} when blank. {@link #sequenceKeyFormat()} controls the physical
 * database sequence key and defaults to {@code namespace:businessKey} when
 * blank. Its supported tokens are {@code %n}, {@code %p}, and {@code %d}
 * (not {@code %s}). Keep the expanded physical key stable and no longer than
 * 64 characters. Different definitions that expand to the same key share one
 * physical sequence.
 *
 * <p>{@link #sequenceLength()} left-pads the sequence with zeroes and defaults
 * to no padding. {@link #datePattern()} defaults to {@code yyyyMMdd} and is
 * relevant only when either template contains {@code %d}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface IdDefinition {
  IdAlgorithm algorithm();

  /**
   * Required for SEGMENT; identifies the namespace portion of the logical name.
   */
  String namespace() default "";

  /**
   * Required for SEGMENT; identifies the business sequence within the namespace.
   */
  String businessKey() default "";

  /**
   * Returned String ID template. Supports %s (sequence), %n (namespace_businessKey),
   * %p (call-time prefix), and %d (formatted current date). Blank defaults to %s.
   */
  String format() default "";

  /**
   * Physical database sequence-key template. Supports %n, %p, and %d (but not %s).
   * Blank defaults to namespace:businessKey.
   */
  String sequenceKeyFormat() default "";

  /**
   * Date pattern used when %d occurs in either template. Defaults to yyyyMMdd.
   */
  String datePattern() default "yyyyMMdd";

  /**
   * Minimum width of the sequence token, left-padded with zeroes; 0 means no padding.
   */
  int sequenceLength() default 0;
}
