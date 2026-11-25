package com.alpha.core.identifier.core;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class IdDefinitionRegistryTest {
    @IdDefinition(algorithm = IdAlgorithm.ULID)
    public record TestUlidId(String value) implements Identifier<String> { }

    @IdDefinition(algorithm = IdAlgorithm.SEGMENT, namespace = "order", businessKey = "sales",
            format = "ORD-%d-%p-%s", sequenceLength = 6, sequenceKeyFormat = "order:sales:%d")
    public record TestSalesId(String value) implements Identifier<String> { }

    @Test void registryResolvesAlgorithmAndConstructsStrongType() {
        var registry = IdDefinitionRegistry.from(List.of(TestUlidId.class, TestSalesId.class));
        var descriptor = registry.require(TestSalesId.class);
        assertThat(descriptor.algorithm()).isEqualTo(IdAlgorithm.SEGMENT);
        assertThat(descriptor.wrap("ORD-20261124-SH-000123")).isEqualTo(new TestSalesId("ORD-20261124-SH-000123"));
        assertThat(descriptor.namespace()).isEqualTo("order");
        assertThat(descriptor.businessKey()).isEqualTo("sales");
        assertThat(descriptor.formatTemplate()).isEqualTo("ORD-%d-%p-%s");
        assertThat(registry.hasAlgorithm(IdAlgorithm.ULID)).isTrue();
    }
}
