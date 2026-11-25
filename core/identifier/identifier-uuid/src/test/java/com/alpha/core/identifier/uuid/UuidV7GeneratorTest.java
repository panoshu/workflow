package com.alpha.core.identifier.uuid;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class UuidV7GeneratorTest {
    @Test void uuidV7HasVersionSevenAndRfcVariant() {
        String value = new UuidV7Generator().nextString();
        assertThat(value).hasSize(36).matches("[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
    }
}
