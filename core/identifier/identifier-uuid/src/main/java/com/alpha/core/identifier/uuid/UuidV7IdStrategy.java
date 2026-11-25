package com.alpha.core.identifier.uuid;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDescriptor;
import com.alpha.core.identifier.api.IdStrategy;

public final class UuidV7IdStrategy implements IdStrategy {
  private final UuidV7Generator generator;

  public UuidV7IdStrategy(UuidV7Generator generator) {
    this.generator = generator;
  }

  @Override
  public IdAlgorithm algorithm() {
    return IdAlgorithm.UUID_V7;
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
