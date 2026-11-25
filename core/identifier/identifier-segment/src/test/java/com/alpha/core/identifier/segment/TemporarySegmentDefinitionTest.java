package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.IdGenerationException;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TemporarySegmentDefinitionTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 25, 9, 30);

  @Test
  void facadeDelegatesToSharedFormatter() {
    TemporarySegmentDefinition temporary =
        new TemporarySegmentDefinition("order", "sales", "ORD-%p-%s", "order:sales:%d", "yyyyMMdd", 6);
    SegmentDefinition equivalent =
        new SegmentDefinition("order", "sales", "ORD-%p-%s", "order:sales:%d", "yyyyMMdd", 6);

    SegmentIdFormatter formatter = new SegmentIdFormatter();
    assertThat(temporary.sequenceKey("SH", NOW)).isEqualTo(formatter.sequenceKey(equivalent, "SH", NOW));
    assertThat(temporary.format(123, "SH", NOW)).isEqualTo("ORD-SH-000123");
  }

  @Test
  void invalidConfigurationIsRejectedLikeSegmentDefinition() {
    assertThatThrownBy(() -> new TemporarySegmentDefinition("order", "", "%s", "", "yyyyMMdd", 0))
        .isInstanceOf(IdGenerationException.class);
    assertThatThrownBy(() -> new TemporarySegmentDefinition(null, "sales", "%s", "", "yyyyMMdd", 0))
        .isInstanceOf(IdGenerationException.class);
  }
}
