package com.alpha.demo.domain;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.types.Identifier;

import java.util.Objects;

@IdDefinition(
    algorithm = IdAlgorithm.SEGMENT,
    namespace = "annuity",
    businessKey = "apply",
    format = "APPLY%d%s",
    sequenceKeyFormat = "annuity:apply:%d",
    sequenceLength = 5
)
public record ApplyId(String value) implements Identifier<String> {
  public ApplyId {
    Objects.requireNonNull(value, "aggregateId must not be null");
    if (value.isBlank()) {
      throw new IllegalArgumentException("aggregateId must not be blank");
    }
  }

  public static ApplyId of(String value) {
    return new ApplyId(value);
  }
}
