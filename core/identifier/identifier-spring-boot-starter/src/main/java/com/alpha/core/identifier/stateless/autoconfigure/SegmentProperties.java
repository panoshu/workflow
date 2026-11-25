package com.alpha.core.identifier.stateless.autoconfigure;

import com.alpha.core.identifier.segment.TemporarySegmentDefinition;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@ConfigurationProperties(prefix = "foundation.id.segment")
public record SegmentProperties(

    @DefaultValue("100")
    int step,

    @DefaultValue("1024")
    int bufferCacheSize,

    @DefaultValue("true")
    boolean verifySchema,

    Map<String, BusinessType> businessTypes

) {

  public SegmentProperties {
    businessTypes = businessTypes == null
        ? Map.of()
        : Collections.unmodifiableMap(new LinkedHashMap<>(businessTypes));
  }

  public void validate() {
    if (step <= 0) {
      throw new IllegalStateException(
          "foundation.id.segment.step must be greater than zero"
      );
    }

    if (bufferCacheSize <= 0) {
      throw new IllegalStateException(
          "foundation.id.segment.buffer-cache-size must be greater than zero"
      );
    }
  }

  public Map<String, TemporarySegmentDefinition> temporaryDefinitions() {
    validate();

    if (businessTypes.isEmpty()) {
      return Map.of();
    }

    Map<String, TemporarySegmentDefinition> definitions = new LinkedHashMap<>();

    businessTypes.forEach((key, value) -> {
      if (key == null || key.isBlank() || value == null) {
        throw new IllegalStateException(
            "foundation.id.segment.business-types contains an invalid entry"
        );
      }

      String normalizedKey = key.trim();

      if (definitions.containsKey(normalizedKey)) {
        throw new IllegalStateException(
            "Duplicate business type: " + normalizedKey
        );
      }

      definitions.put(normalizedKey, value.toDefinition());
    });

    return Collections.unmodifiableMap(definitions);
  }

  public record BusinessType(

      String namespace,

      String businessKey,

      @DefaultValue("%s")
      String format,

      @DefaultValue("")
      String sequenceKeyFormat,

      @DefaultValue("yyyyMMdd")
      String datePattern,

      int sequenceLength

  ) {

    TemporarySegmentDefinition toDefinition() {
      return new TemporarySegmentDefinition(
          namespace,
          businessKey,
          format,
          sequenceKeyFormat,
          datePattern,
          sequenceLength
      );
    }
  }
}
