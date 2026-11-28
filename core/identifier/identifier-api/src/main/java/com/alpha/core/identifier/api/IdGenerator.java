package com.alpha.core.identifier.api;

/**
 * Generates declared strongly-typed IDs and ad-hoc string IDs.
 */
public interface IdGenerator {

  <T> T nextId(Class<T> idClass, String prefix);

  default <T> T nextId(Class<T> idClass) {
    return nextId(idClass, null);
  }

  /**
   * Generates a temporary string ID using ULID or UUID_V7.
   */
  String nextId(IdAlgorithm algorithm);

  /**
   * Generates a temporary business string ID using a configured SEGMENT business type.
   */
  String nextId(IdAlgorithm algorithm, String bizType);

  /**
   * Generates a configured business number using the SEGMENT algorithm.
   */
  default String nextBusinessId(String bizType) {
    return nextId(IdAlgorithm.SEGMENT, bizType);
  }
}
