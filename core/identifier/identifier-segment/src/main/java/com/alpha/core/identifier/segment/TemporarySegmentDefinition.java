package com.alpha.core.identifier.segment;

import java.time.LocalDateTime;

/**
 * Immutable configuration for one temporary SEGMENT business type.
 */
public record TemporarySegmentDefinition(
    String namespace,
    String businessKey,
    String format,
    String sequenceKeyFormat,
    String datePattern,
    int sequenceLength) {

  private static final SegmentIdFormatter FORMATTER = new SegmentIdFormatter();

  public TemporarySegmentDefinition {
    SegmentDefinition validated = new SegmentDefinition(
        namespace, businessKey, format, sequenceKeyFormat, datePattern, sequenceLength);
    namespace = validated.namespace();
    businessKey = validated.businessKey();
    format = validated.format();
    sequenceKeyFormat = validated.sequenceKeyFormat();
    datePattern = validated.datePattern();
  }

  public SegmentDefinition asSegmentDefinition() {
    return new SegmentDefinition(namespace, businessKey, format,
        sequenceKeyFormat, datePattern, sequenceLength);
  }

  /**
   * Compatibility facade; delegates to the shared formatter.
   */
  public String sequenceKey(String prefix, LocalDateTime now) {
    return FORMATTER.sequenceKey(asSegmentDefinition(), prefix, now);
  }

  /**
   * Compatibility facade; delegates to the shared formatter.
   */
  public String format(long sequence, String prefix, LocalDateTime now) {
    return FORMATTER.format(asSegmentDefinition(), sequence, prefix, now);
  }
}
