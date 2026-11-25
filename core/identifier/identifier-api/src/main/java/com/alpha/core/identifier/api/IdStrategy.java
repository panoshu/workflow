package com.alpha.core.identifier.api;


/**
 * One implementation per algorithm.
 */
public interface IdStrategy {
  IdAlgorithm algorithm();

  /**
   * Generates the underlying value for a declared ID type.
   */
  Object generate(IdDescriptor definition, String prefix);

  /**
   * Generates a temporary ID without a declared Java ID type.
   */
  default String generateTemporary() {
    throw new IdGenerationException(IdErrors.ID_TEMPORARY_GENERATION_UNSUPPORTED);
  }

  /**
   * Generates a temporary business ID. Only SEGMENT strategies should implement this.
   */
  default String generateTemporary(String bizType) {
    throw new IdGenerationException(IdErrors.ID_TEMPORARY_GENERATION_UNSUPPORTED);
  }
}
