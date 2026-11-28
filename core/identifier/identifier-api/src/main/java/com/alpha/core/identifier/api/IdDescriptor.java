package com.alpha.core.identifier.api;

import java.lang.invoke.MethodHandle;
import java.util.Objects;

/**
 * Immutable runtime representation of an {@link IdDefinition}.
 *
 * <p>Only stores declaration metadata. Algorithm-specific interpretation
 * belongs to the corresponding IdStrategy implementation.
 */
public final class IdDescriptor {
  private final Class<?> idClass;
  private final Class<?> valueType;
  private final IdAlgorithm algorithm;
  private final String namespace;
  private final String businessKey;
  private final String format;
  private final String sequenceKeyFormat;
  private final String datePattern;
  private final int sequenceLength;
  private final MethodHandle constructor;

  public IdDescriptor(Class<?> idClass, Class<?> valueType, IdDefinition annotation, MethodHandle constructor) {
    this.idClass = Objects.requireNonNull(idClass, "idClass");
    this.valueType = Objects.requireNonNull(valueType, "valueType");
    Objects.requireNonNull(annotation, "annotation");
    this.algorithm = Objects.requireNonNull(annotation.algorithm(), "algorithm");
    this.namespace = annotation.namespace();
    this.businessKey = annotation.businessKey();
    this.format = annotation.format();
    this.sequenceKeyFormat = annotation.sequenceKeyFormat();
    this.datePattern = annotation.datePattern();
    this.sequenceLength = annotation.sequenceLength();
    this.constructor = Objects.requireNonNull(constructor, "constructor");
    validate();
  }

  private void validate() {
    String className = idClass.getName();
    if (valueType != String.class && valueType != Long.class && valueType != long.class) {
      throw new IdGenerationException(IdErrors.ID_TYPE_ERROR)
          .withLogDetail("ID 类型泛型值类型仅支持 String 或 Long")
          .withContext("idClass", className)
          .withContext("actualValueType", valueType.getName());
    }
    if ((algorithm == IdAlgorithm.ULID || algorithm == IdAlgorithm.UUID_V7) && valueType != String.class) {
      throw new IdGenerationException(IdErrors.ID_TYPE_ERROR)
          .withLogDetail("ULID / UUID_V7 算法的 Identifier 值类型必须为 String")
          .withContext("idClass", className)
          .withContext("algorithm", algorithm)
          .withContext("actualValueType", valueType.getName());
    }
    if (algorithm != IdAlgorithm.SEGMENT
        && (!format.isBlank()
        || !sequenceKeyFormat.isBlank()
        || sequenceLength != 0
        || !namespace.isBlank()
        || !businessKey.isBlank())) {
      throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR)
          .withLogDetail("非 SEGMENT 算法禁止配置 namespace/businessKey/format/sequenceKeyFormat/sequenceLength 属性")
          .withContext("idClass", className)
          .withContext("algorithm", algorithm);
    }
  }

  public Class<?> idClass() {
    return idClass;
  }

  public Class<?> valueType() {
    return valueType;
  }

  public IdAlgorithm algorithm() {
    return algorithm;
  }

  public String namespace() {
    return namespace;
  }

  public String businessKey() {
    return businessKey;
  }

  public String formatTemplate() {
    return format;
  }

  public String sequenceKeyFormat() {
    return sequenceKeyFormat;
  }

  public String datePattern() {
    return datePattern;
  }

  public int sequenceLength() {
    return sequenceLength;
  }

  public String baseName() {
    return namespace + "_" + businessKey;
  }

  public Object wrap(Object value) {
    try {
      return constructor.invoke(value);
    } catch (Throwable e) {
      throw new IdGenerationException(IdErrors.ID_INSTANTIATION_ERROR, e)
          .withLogDetail("调用 ID 构造器实例化失败")
          .withContext("idClass", idClass.getName())
          .withContext("rawValue", value);
    }
  }
}
