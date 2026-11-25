package com.alpha.core.identifier.api;

import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** IdDescriptor 的构造校验、元数据快照与强类型包装行为。 */
class IdDescriptorTest {

  @IdDefinition(algorithm = IdAlgorithm.SEGMENT, namespace = "order", businessKey = "seq",
      format = "OD%s", sequenceKeyFormat = "ORDER_%d", datePattern = "yyyyMM", sequenceLength = 8)
  private record SegmentId(String value) implements Identifier<String> { }

  @IdDefinition(algorithm = IdAlgorithm.SEGMENT)
  private record LongId(Long value) implements Identifier<Long> { }

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  private record UlidId(String value) implements Identifier<String> { }

  @IdDefinition(algorithm = IdAlgorithm.UUID_V7)
  private record UuidId(String value) implements Identifier<String> { }

  @IdDefinition(algorithm = IdAlgorithm.ULID, format = "U%s")
  private record UlidWithFormat(String value) implements Identifier<String> { }

  @IdDefinition(algorithm = IdAlgorithm.ULID, sequenceKeyFormat = "K%d")
  private record UlidWithSequenceKey(String value) implements Identifier<String> { }

  @IdDefinition(algorithm = IdAlgorithm.ULID, namespace = "ns")
  private record UlidWithNamespace(String value) implements Identifier<String> { }

  @IdDefinition(algorithm = IdAlgorithm.ULID, businessKey = "bk")
  private record UlidWithBusinessKey(String value) implements Identifier<String> { }

  @IdDefinition(algorithm = IdAlgorithm.UUID_V7, sequenceLength = 4)
  private record UuidWithSequenceLength(String value) implements Identifier<String> { }

  private static MethodHandle constructor(Class<?> idClass, Class<?> valueType) {
    try {
      return MethodHandles.lookup().findConstructor(idClass, MethodType.methodType(void.class, valueType));
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(e);
    }
  }

  private static IdDescriptor descriptor(Class<?> idClass, Class<?> valueType) {
    return new IdDescriptor(idClass, valueType, idClass.getAnnotation(IdDefinition.class),
        constructor(idClass, valueType));
  }

  private static IdDescriptor descriptorWithValueType(Class<?> idClass, Class<?> valueType) {
    // 值类型校验发生在 wrap 之前，此处只需一个非空 MethodHandle 占位
    return new IdDescriptor(idClass, valueType, idClass.getAnnotation(IdDefinition.class),
        MethodHandles.identity(Object.class));
  }

  @Test
  void nullConstructorArgumentsAreRejected() {
    IdDefinition annotation = SegmentId.class.getAnnotation(IdDefinition.class);
    MethodHandle ctor = constructor(SegmentId.class, String.class);

    assertThatNullPointerException().isThrownBy(
        () -> new IdDescriptor(null, String.class, annotation, ctor)).withMessage("idClass");
    assertThatNullPointerException().isThrownBy(
        () -> new IdDescriptor(SegmentId.class, null, annotation, ctor)).withMessage("valueType");
    assertThatNullPointerException().isThrownBy(
        () -> new IdDescriptor(SegmentId.class, String.class, null, ctor)).withMessage("annotation");
    assertThatNullPointerException().isThrownBy(
        () -> new IdDescriptor(SegmentId.class, String.class, annotation, null)).withMessage("constructor");
  }

  @Test
  void declaredMetadataIsExposedVerbatim() {
    IdDescriptor descriptor = descriptor(SegmentId.class, String.class);

    assertThat(descriptor.idClass()).isEqualTo(SegmentId.class);
    assertThat(descriptor.valueType()).isEqualTo(String.class);
    assertThat(descriptor.algorithm()).isEqualTo(IdAlgorithm.SEGMENT);
    assertThat(descriptor.namespace()).isEqualTo("order");
    assertThat(descriptor.businessKey()).isEqualTo("seq");
    assertThat(descriptor.formatTemplate()).isEqualTo("OD%s");
    assertThat(descriptor.sequenceKeyFormat()).isEqualTo("ORDER_%d");
    assertThat(descriptor.datePattern()).isEqualTo("yyyyMM");
    assertThat(descriptor.sequenceLength()).isEqualTo(8);
    assertThat(descriptor.baseName()).isEqualTo("order_seq");
  }

  @Test
  void unsupportedValueTypesAreRejectedWithTypeError() {
    assertThatThrownBy(() -> descriptorWithValueType(UlidId.class, Integer.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_TYPE_ERROR.code()));
    assertThatThrownBy(() -> descriptorWithValueType(UlidId.class, int.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_TYPE_ERROR.code()));
  }

  @Test
  void ulidAndUuidV7RequireStringValueType() {
    assertThatThrownBy(() -> descriptorWithValueType(UlidId.class, Long.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_TYPE_ERROR.code()));
    assertThatThrownBy(() -> descriptorWithValueType(UuidId.class, long.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_TYPE_ERROR.code()));
  }

  @Test
  void segmentAllowsStringLongAndPrimitiveLongValueTypes() {
    assertThat(descriptorWithValueType(SegmentId.class, String.class).valueType()).isEqualTo(String.class);
    assertThat(descriptorWithValueType(LongId.class, Long.class).valueType()).isEqualTo(Long.class);
    assertThat(descriptorWithValueType(LongId.class, long.class).valueType()).isEqualTo(long.class);
  }

  @Test
  void segmentSettingsOnNonSegmentAlgorithmsAreRejectedWithFormatError() {
    assertFormatError(() -> descriptor(UlidWithFormat.class, String.class));
    assertFormatError(() -> descriptor(UlidWithSequenceKey.class, String.class));
    assertFormatError(() -> descriptor(UlidWithNamespace.class, String.class));
    assertFormatError(() -> descriptor(UlidWithBusinessKey.class, String.class));
    assertFormatError(() -> descriptor(UuidWithSequenceLength.class, String.class));
  }

  @Test
  void wrapBuildsStronglyTypedValues() {
    assertThat(descriptor(SegmentId.class, String.class).wrap("OD-1"))
        .isEqualTo(new SegmentId("OD-1"));
    assertThat(descriptor(LongId.class, Long.class).wrap(42L))
        .isEqualTo(new LongId(42L));
  }

  @Test
  void wrapFailuresAreReportedAsInstantiationError() {
    IdDescriptor descriptor = descriptor(SegmentId.class, String.class);

    assertThatThrownBy(() -> descriptor.wrap(42))
        .isInstanceOfSatisfying(IdGenerationException.class, e -> {
          assertThat(e.code()).isEqualTo(IdErrors.ID_INSTANTIATION_ERROR.code());
          assertThat(e.getCause()).isNotNull();
        });
  }

  private static void assertFormatError(org.assertj.core.api.ThrowableAssert.ThrowingCallable callable) {
    assertThatThrownBy(callable)
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_FORMAT_ERROR.code()));
  }
}
