package com.alpha.core.identifier.core;

import com.alpha.core.identifier.api.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TemporaryIdGenerationTest {
    @Test
    void shouldDispatchTemporaryUlidAndUuid() {
        IdStrategy ulid = strategy(IdAlgorithm.ULID, "ulid-value");
        IdStrategy uuid = strategy(IdAlgorithm.UUID_V7, "uuid-value");
        IdGenerator generator = new DispatchingIdGenerator(IdDefinitionRegistry.from(List.of()), List.of(ulid, uuid));
        assertThat(generator.nextId(IdAlgorithm.ULID)).isEqualTo("ulid-value");
        assertThat(generator.nextId(IdAlgorithm.UUID_V7)).isEqualTo("uuid-value");
    }

    @Test
    void shouldExposeSemanticBusinessIdShortcut() {
        IdStrategy segment = new IdStrategy() {
            @Override public IdAlgorithm algorithm() { return IdAlgorithm.SEGMENT; }
            @Override public Object generate(IdDescriptor definition, String prefix) { return null; }
            @Override public String generateTemporary(String bizType) { return "business:" + bizType; }
        };
        IdGenerator generator = new DispatchingIdGenerator(
                IdDefinitionRegistry.from(List.of()), List.of(segment));

        assertThat(generator.nextBusinessId("ORDER")).isEqualTo("business:ORDER");
    }

    @Test
    void shouldRejectUnsupportedTemporaryOverloads() {
        IdGenerator generator = new DispatchingIdGenerator(IdDefinitionRegistry.from(List.of()), List.of());
        assertThatThrownBy(() -> generator.nextId(IdAlgorithm.SEGMENT))
                .isInstanceOf(IdGenerationException.class);
        assertThatThrownBy(() -> generator.nextId(IdAlgorithm.ULID, "ORDER"))
                .isInstanceOf(IdGenerationException.class);
    }

    private static IdStrategy strategy(IdAlgorithm algorithm, String value) {
        return new IdStrategy() {
            @Override public IdAlgorithm algorithm() { return algorithm; }
            @Override public Object generate(IdDescriptor definition, String prefix) { return value; }
            @Override public String generateTemporary() { return value; }
        };
    }
}
