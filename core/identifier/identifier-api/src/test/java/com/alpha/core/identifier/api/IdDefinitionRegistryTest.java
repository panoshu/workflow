package com.alpha.core.identifier.api;

import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IdDefinitionRegistryTest {
  @Test
  void registryResolvesAlgorithmAndConstructsStrongType() {
    var registry = IdDefinitionRegistry.from(List.of(TestUlidId.class, TestSalesId.class));
    var descriptor = registry.require(TestSalesId.class);
    assertThat(descriptor.algorithm()).isEqualTo(IdAlgorithm.SEGMENT);
    assertThat(descriptor.wrap("ORD-20261124-SH-000123")).isEqualTo(new TestSalesId("ORD-20261124-SH-000123"));
    assertThat(descriptor.sequenceKey("SH", LocalDateTime.of(2026, 11, 24, 12, 0)))
        .isEqualTo("order:sales:20261124");
    assertThat(descriptor.formatSequence(123, "SH", LocalDateTime.of(2026, 11, 24, 12, 0)))
        .isEqualTo("ORD-20261124-SH-000123");
    assertThat(registry.hasAlgorithm(IdAlgorithm.ULID)).isTrue();
  }

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  public record TestUlidId(String value) implements Identifier<String> {
  }

  @IdDefinition(algorithm = IdAlgorithm.SEGMENT, namespace = "order", businessKey = "sales",
      format = "ORD-%d-%p-%s", sequenceLength = 6, sequenceKeyFormat = "order:sales:%d")
  public record TestSalesId(String value) implements Identifier<String> {
  }
}
