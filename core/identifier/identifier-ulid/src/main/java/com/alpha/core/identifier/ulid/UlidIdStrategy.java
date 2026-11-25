package com.alpha.core.identifier.ulid;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDescriptor;
import com.alpha.core.identifier.api.IdStrategy;

public final class UlidIdStrategy implements IdStrategy {
  private final UlidGenerator generator;

  public UlidIdStrategy(UlidGenerator generator) {
    this.generator = generator;
  }

  @Override
  public IdAlgorithm algorithm() {
    return IdAlgorithm.ULID;
  }

  @Override
  public Object generate(IdDescriptor definition, String prefix) {
    return generator.nextString();
  }

  @Override
  public String generateTemporary() {
    return generator.nextString();
  }
}
