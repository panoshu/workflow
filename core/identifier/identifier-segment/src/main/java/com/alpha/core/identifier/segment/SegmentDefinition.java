package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDescriptor;
import com.alpha.core.identifier.api.IdErrors;
import com.alpha.core.identifier.api.IdGenerationException;

import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Common immutable formatting and physical-sequence definition for all SEGMENT IDs.
 *
 */
public record SegmentDefinition(
    String namespace,
    String businessKey,
    String format,
    String sequenceKeyFormat,
    String datePattern,
    int sequenceLength) {

  private static final ConcurrentMap<String, DateTimeFormatter> DATE_FORMATTERS = new ConcurrentHashMap<>();

  public SegmentDefinition {
    namespace = Objects.requireNonNullElse(namespace, "").trim();
    businessKey = Objects.requireNonNullElse(businessKey, "").trim();
    format = Objects.requireNonNullElse(format, "");
    sequenceKeyFormat = Objects.requireNonNullElse(sequenceKeyFormat, "");
    datePattern = Objects.requireNonNullElse(datePattern, "yyyyMMdd");

    if (namespace.isBlank() || businessKey.isBlank() || sequenceLength < 0) {
      throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
          .withLogDetail("SEGMENT 算法必须配置非空的 namespace 和 businessKey 且 sequenceLength 必须大于等于 0")
          .withContext("namespace", namespace)
          .withContext("businessKey", businessKey)
          .withContext("sequenceLength", sequenceLength);

    }
    validateTemplate(format, true);
    validateTemplate(sequenceKeyFormat, false);
    if (format.contains("%d") || sequenceKeyFormat.contains("%d")) {
      if (datePattern.isBlank()) {
        throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR)
            .withLogDetail("SEGMENT 算法必须配置非空的 datePattern")
            .withContext("namespace", namespace)
            .withContext("businessKey", businessKey);
      }
      try {
        dateFormatter(datePattern);
      } catch (RuntimeException ex) {
        throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR, ex);
      }
    }
  }

  public static DateTimeFormatter dateFormatter(String pattern) {
    return DATE_FORMATTERS.computeIfAbsent(pattern, DateTimeFormatter::ofPattern);
  }

  public static SegmentDefinition from(IdDescriptor descriptor) {
    if (descriptor.algorithm() != IdAlgorithm.SEGMENT) {
      throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
          .withLogDetail("ID 算法必须是 SEGMENT 类型")
          .withContext("idClass", descriptor.idClass().getName())
          .withContext("namespace", descriptor.namespace())
          .withContext("businessKey", descriptor.businessKey());
    }
    return new SegmentDefinition(descriptor.namespace(), descriptor.businessKey(),
        descriptor.formatTemplate(), descriptor.sequenceKeyFormat(),
        descriptor.datePattern(), descriptor.sequenceLength());
  }

  private static void validateTemplate(String template, boolean allowSequence) {
    for (int i = 0; i < template.length(); i++) {
      if (template.charAt(i) != '%') continue;
      if (++i >= template.length()) throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR);
      char token = template.charAt(i);
      if (token != 'n' && token != 'p' && token != 'd' && !(allowSequence && token == 's')) {
        throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR);
      }
    }
    if (allowSequence && !template.isBlank() && !template.contains("%s")) {
      throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR);
    }
  }
}
