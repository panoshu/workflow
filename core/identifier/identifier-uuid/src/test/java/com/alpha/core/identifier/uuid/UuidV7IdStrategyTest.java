package com.alpha.core.identifier.uuid;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.identifier.api.IdDescriptor;
import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class UuidV7IdStrategyTest {

  private static final String UUID_V7_PATTERN =
      "[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";

  private static IdDescriptor descriptor() {
    try {
      IdDefinition annotation = TestUuidId.class.getAnnotation(IdDefinition.class);
      return new IdDescriptor(TestUuidId.class, String.class, annotation,
          MethodHandles.privateLookupIn(TestUuidId.class, MethodHandles.lookup())
              .unreflectConstructor(TestUuidId.class.getDeclaredConstructor(String.class)));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  private static long timestampOf(String uuid) {
    // UUIDv7 字符串前 12 个十六进制字符（去掉连字符）即 48 位毫秒时间戳
    return Long.parseLong(uuid.substring(0, 8) + uuid.substring(9, 13), 16);
  }

  @Test
  void strategyExposesUuidV7Algorithm() {
    assertThat(new UuidV7IdStrategy(new UuidV7Generator()).algorithm()).isEqualTo(IdAlgorithm.UUID_V7);
  }

  @Test
  void declaredGenerationIgnoresPrefixAndProducesRfc9562UuidV7() {
    UuidV7IdStrategy strategy = new UuidV7IdStrategy(new UuidV7Generator());
    String value = (String) strategy.generate(descriptor(), "SH");
    assertThat(value).matches(UUID_V7_PATTERN).hasSize(36);
  }

  @Test
  void temporaryGenerationProducesRfc9562UuidV7() {
    assertThat(new UuidV7IdStrategy(new UuidV7Generator()).generateTemporary()).matches(UUID_V7_PATTERN);
  }

  @Test
  void timestampPartAdvancesWithWallClock() throws InterruptedException {
    UuidV7IdStrategy strategy = new UuidV7IdStrategy(new UuidV7Generator());
    long first = timestampOf(strategy.generateTemporary());
    Thread.sleep(50);
    long second = timestampOf(strategy.generateTemporary());
    assertThat(second).isGreaterThan(first);
  }

  @Test
  void generatedIdsAreUniqueAcrossSamples() {
    UuidV7IdStrategy strategy = new UuidV7IdStrategy(new UuidV7Generator());
    Set<String> seen = new HashSet<>(1000);
    for (int i = 0; i < 1000; i++) {
      seen.add(strategy.generateTemporary());
    }
    assertThat(seen).hasSize(1000);
  }

  @IdDefinition(algorithm = IdAlgorithm.UUID_V7)
  record TestUuidId(String value) implements Identifier<String> {
  }
}
