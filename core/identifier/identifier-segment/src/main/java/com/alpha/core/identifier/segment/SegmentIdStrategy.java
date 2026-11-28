package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import java.util.logging.Logger;

/**
 * Database-backed sequence strategy for declared and configured temporary SEGMENT IDs.
 */
public final class SegmentIdStrategy implements IdStrategy, AutoCloseable {
  private static final Logger LOGGER = Logger.getLogger(SegmentIdStrategy.class.getName());
  private final SegmentIdSource source;
  private final int step;
  private final Clock clock;
  private final Map<String, SegmentDefinition> temporaryDefinitions;
  private final SegmentIdFormatter formatter = new SegmentIdFormatter();

  public SegmentIdStrategy(SegmentIdSource source, int step, Clock clock) {
    this(source, step, clock, Map.of(), java.util.List.of());
  }

  public SegmentIdStrategy(SegmentIdSource source, int step, Clock clock,
                           Map<String, TemporarySegmentDefinition> temporaryDefinitions) {
    this(source, step, clock, temporaryDefinitions, java.util.List.of());
  }

  public SegmentIdStrategy(SegmentIdSource source, int step, Clock clock,
                           Map<String, TemporarySegmentDefinition> temporaryDefinitions,
                           Collection<IdDescriptor> declaredDefinitions) {
    if (step <= 0) throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
        .withLogDetail("号段步长 <= 0")
        .withContext("step", step);
    this.source = Objects.requireNonNull(source, "source");
    this.step = step;
    this.clock = Objects.requireNonNull(clock, "clock");
    Map<String, TemporarySegmentDefinition> normalizedDefinitions = new LinkedHashMap<>();
    temporaryDefinitions.forEach((bizType, definition) -> {
      if (bizType == null || bizType.isBlank() || definition == null
          || normalizedDefinitions.putIfAbsent(bizType.trim(), definition) != null) {
        throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
            .withLogDetail("未找到对应的业务号段配置")
            .withContext("bizType", bizType);
      }
    });
    Map<String, SegmentDefinition> definitions = new HashMap<>();
    normalizedDefinitions.forEach((bizType, definition) ->
        definitions.put(bizType, definition.asSegmentDefinition()));
    this.temporaryDefinitions = Map.copyOf(definitions);
    warnOnSharedSequences(normalizedDefinitions, Objects.requireNonNull(declaredDefinitions, "declaredDefinitions"), this.clock);
  }

  private static void warnOnSharedSequences(
      Map<String, TemporarySegmentDefinition> temporaryDefinitions,
      Collection<IdDescriptor> declaredDefinitions, Clock clock) {
    Map<String, String> owners = new HashMap<>();
    SegmentIdFormatter formatter = new SegmentIdFormatter();
    LocalDateTime now = LocalDateTime.now(clock);

    for (IdDescriptor descriptor : declaredDefinitions) {
      if (descriptor.algorithm() != IdAlgorithm.SEGMENT) continue;
      SegmentDefinition definition = SegmentDefinition.from(descriptor);
      String key = formatter.sequenceKey(definition, null, now);
      validateSequenceKey(key);
      warnIfShared(owners, key, descriptor.idClass().getName());
    }

    temporaryDefinitions.forEach((bizType, definition) -> {
      String key = formatter.sequenceKey(definition.asSegmentDefinition(), null, now);
      validateSequenceKey(key);
      warnIfShared(owners, key, "business type " + bizType);
    });
  }

  private static void warnIfShared(Map<String, String> owners, String key, String owner) {
    String previous = owners.putIfAbsent(key, owner);
    if (previous != null) {
      LOGGER.warning(() -> "SEGMENT definitions '" + previous + "' and '" + owner
          + "' share physical seq_key '" + key + "'; they will consume one common sequence");
    }
  }

  private static void validateSequenceKey(String sequenceKey) {
    if (sequenceKey == null || sequenceKey.isBlank() || sequenceKey.length() > 64) {
      throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR);
    }
  }

  @Override
  public IdAlgorithm algorithm() {
    return IdAlgorithm.SEGMENT;
  }

  @Override
  public Object generate(IdDescriptor definition, String prefix) {
    LocalDateTime now = LocalDateTime.now(clock);
    SegmentDefinition segmentDefinition = SegmentDefinition.from(definition);
    String sequenceKey = formatter.sequenceKey(segmentDefinition, prefix, now);
    validateSequenceKey(sequenceKey);
    long sequence = source.nextLong(sequenceKey, step);
    return (definition.valueType() == Long.class || definition.valueType() == long.class)
        ? sequence
        : formatter.format(segmentDefinition, sequence, prefix, now);
  }

  @Override
  public String generateTemporary(String bizType) {
    if (bizType == null || bizType.isBlank()) {
      throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
          .withLogDetail("未找到对应的临时业务号段配置")
          .withContext("bizType", bizType);
    }
    SegmentDefinition definition = temporaryDefinitions.get(bizType.trim());
    if (definition == null) throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR);
    LocalDateTime now = LocalDateTime.now(clock);
    String sequenceKey = formatter.sequenceKey(definition, null, now);
    validateSequenceKey(sequenceKey);
    long sequence = source.nextLong(sequenceKey, step);
    return formatter.format(definition, sequence, null, now);
  }

  @Override
  public void close() {
    source.close();
  }
}
