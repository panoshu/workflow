package com.alpha.core.identifier.ulid;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.identifier.api.IdDescriptor;
import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class UlidIdStrategyTest {

  private static final String ULID_PATTERN = "[0-7][0-9A-HJKMNP-TV-Z]{25}";

  private static IdDescriptor descriptor() {
    try {
      IdDefinition annotation = TestUlidId.class.getAnnotation(IdDefinition.class);
      return new IdDescriptor(TestUlidId.class, String.class, annotation,
          MethodHandles.privateLookupIn(TestUlidId.class, MethodHandles.lookup())
              .unreflectConstructor(TestUlidId.class.getDeclaredConstructor(String.class)));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  void strategyExposesUlidAlgorithm() {
    assertThat(new UlidIdStrategy(new UlidGenerator()).algorithm()).isEqualTo(IdAlgorithm.ULID);
  }

  @Test
  void declaredGenerationIgnoresPrefixAndProducesCanonicalUlid() {
    UlidIdStrategy strategy = new UlidIdStrategy(new UlidGenerator());
    String value = (String) strategy.generate(descriptor(), "SH");
    assertThat(value).matches(ULID_PATTERN).hasSize(26);
  }

  @Test
  void temporaryGenerationProducesCanonicalUlid() {
    assertThat(new UlidIdStrategy(new UlidGenerator()).generateTemporary()).matches(ULID_PATTERN);
  }

  @Test
  void generatedIdsAreUniqueAcrossSamples() {
    UlidIdStrategy strategy = new UlidIdStrategy(new UlidGenerator());
    Set<String> seen = new HashSet<>(1000);
    for (int i = 0; i < 1000; i++) {
      seen.add(strategy.generateTemporary());
    }
    assertThat(seen).hasSize(1000);
  }

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  record TestUlidId(String value) implements Identifier<String> {
  }
}
