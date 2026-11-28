package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.IdErrors;
import com.alpha.core.identifier.api.IdGenerationException;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Single implementation of SEGMENT sequence-key expansion and string formatting.
 */
public final class SegmentIdFormatter {

  public String sequenceKey(SegmentDefinition definition, String prefix, LocalDateTime now) {
    String template = definition.sequenceKeyFormat().isBlank()
        ? definition.namespace() + ":" + definition.businessKey()
        : definition.sequenceKeyFormat();
    return apply(definition, template, null, prefix, now);
  }

  public String format(SegmentDefinition definition, long sequence, String prefix, LocalDateTime now) {
    String value = Long.toString(sequence);
    int length = definition.sequenceLength();
    if (length > value.length()) value = "0".repeat(length - value.length()) + value;
    String template = definition.format().isBlank() ? "%s" : definition.format();
    return apply(definition, template, value, prefix, now);
  }

  private String apply(
      SegmentDefinition definition, String template, String sequence, String prefix, LocalDateTime now) {
    DateTimeFormatter dateFormatter = template.contains("%d")
        ? SegmentDefinition.dateFormatter(definition.datePattern()) : null;
    StringBuilder result = new StringBuilder(template.length() + 24);
    for (int i = 0; i < template.length(); i++) {
      char ch = template.charAt(i);
      if (ch != '%') {
        result.append(ch);
        continue;
      }
      char token = template.charAt(++i);
      switch (token) {
        case 'n' -> result.append(definition.namespace()).append('_').append(definition.businessKey());
        case 'p' -> result.append(prefix == null ? "" : prefix);
        case 's' -> {
          if (sequence == null) throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR);
          result.append(sequence);
        }
        case 'd' -> {
          if (dateFormatter == null || now == null) {
            throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR);
          }
          result.append(dateFormatter.format(now));
        }
        default -> throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR);
      }
    }
    return result.toString();
  }
}
