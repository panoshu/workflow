package com.alpha.core.identifier.ulid;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class UlidGeneratorTest {
    @Test void ulidHas26CrockfordCharactersAndValidLeadingRange() {
        String value = new UlidGenerator().nextString();
        assertThat(value).hasSize(26).matches("[0-7][0-9A-HJKMNP-TV-Z]{25}");
    }
}
