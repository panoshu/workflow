package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.IdGenerationException;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SegmentIdFormatterTest {

  private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 25, 9, 30);

  @Test
  void sequenceKeyDefaultsToNamespaceColonBusinessKey() {
    SegmentDefinition definition = new SegmentDefinition("order", "sales", "%s", "", "yyyyMMdd", 0);
    assertThat(new SegmentIdFormatter().sequenceKey(definition, "SH", NOW)).isEqualTo("order:sales");
  }

  @Test
  void sequenceKeyExpandsCustomTemplateWithDateToken() {
    SegmentDefinition definition =
        new SegmentDefinition("order", "sales", "%s", "order:sales:%d", "yyyyMMdd", 0);
    assertThat(new SegmentIdFormatter().sequenceKey(definition, "SH", NOW)).isEqualTo("order:sales:20261125");
  }

  @Test
  void formatPadsSequenceToConfiguredLength() {
    SegmentDefinition definition =
        new SegmentDefinition("order", "sales", "ORD-%d-%p-%s", "order:sales:%d", "yyyyMMdd", 6);
    SegmentIdFormatter formatter = new SegmentIdFormatter();
    assertThat(formatter.format(definition, 123, "SH", NOW)).isEqualTo("ORD-20261125-SH-000123");
    // 超出宽度的序号不截断
    assertThat(formatter.format(definition, 1234567, "SH", NOW)).isEqualTo("ORD-20261125-SH-1234567");
  }

  @Test
  void nullPrefixExpandsToEmptyAndBlankFormatFallsBackToRawSequence() {
    SegmentDefinition padded = new SegmentDefinition("order", "sales", "ORD-%p-%s", "", "yyyyMMdd", 0);
    assertThat(new SegmentIdFormatter().format(padded, 42, null, NOW)).isEqualTo("ORD--42");

    SegmentDefinition raw = new SegmentDefinition("order", "sales", "", "", "yyyyMMdd", 0);
    assertThat(new SegmentIdFormatter().format(raw, 42, null, NOW)).isEqualTo("42");
  }

  @Test
  void namespaceTokenExpandsToLogicalName() {
    SegmentDefinition definition = new SegmentDefinition("order", "sales", "%n_%s", "", "yyyyMMdd", 0);
    assertThat(new SegmentIdFormatter().format(definition, 7, null, NOW)).isEqualTo("order_sales_7");
  }

  @Test
  void dateFormatterIsCachedPerPattern() {
    assertThat(SegmentDefinition.dateFormatter("yyyyMMdd"))
        .isSameAs(SegmentDefinition.dateFormatter("yyyyMMdd"));
  }
}
