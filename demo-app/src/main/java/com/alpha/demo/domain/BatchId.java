package com.alpha.demo.domain;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.types.Identifier;

import java.util.Objects;

@IdDefinition(
    algorithm = IdAlgorithm.SEGMENT,
    namespace = "annuity",
    businessKey = "batch",
    format = "BAT%d%s",
    sequenceKeyFormat = "annuity:batch:%d",
    sequenceLength = 5
)
public record BatchId(String value) implements Identifier<String> {
  public BatchId {
    Objects.requireNonNull(value, "batchId must not be null");
    if (value.isBlank()) {
      throw new IllegalArgumentException("batchId must not be blank");
    }
  }

  public static BatchId of(String value) {
    return new BatchId(value);
  }
}
