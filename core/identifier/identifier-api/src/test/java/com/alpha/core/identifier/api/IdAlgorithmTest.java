package com.alpha.core.identifier.api;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 算法枚举是外部契约：常量集合与声明顺序保持稳定。
 */
class IdAlgorithmTest {

  @Test
  void algorithmConstantsAreStable() {
    assertThat(IdAlgorithm.values()).containsExactly(
        IdAlgorithm.SEGMENT,
        IdAlgorithm.SNOWFLAKE,
        IdAlgorithm.ULID,
        IdAlgorithm.UUID_V7);
  }

  @Test
  void eachConstantCanBeLookedUpByName() {
    for (IdAlgorithm algorithm : IdAlgorithm.values()) {
      assertThat(IdAlgorithm.valueOf(algorithm.name())).isSameAs(algorithm);
    }
  }
}
