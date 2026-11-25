package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.identifier.api.IdDescriptor;
import com.alpha.core.identifier.api.IdGenerationException;
import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SegmentIdStrategyTest {

  private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-25T00:00:00Z"), ZoneOffset.UTC);

  private SegmentIdSource source;
  private SegmentIdStrategy strategy;

  @AfterEach
  void tearDown() {
    if (strategy != null) {
      strategy.close();
    } else if (source != null) {
      source.close();
    }
    source = null;
    strategy = null;
  }

  @IdDefinition(algorithm = IdAlgorithm.SEGMENT, namespace = "order", businessKey = "sales",
      format = "ORD-%d-%p-%s", sequenceLength = 6, sequenceKeyFormat = "order:sales:%d")
  private record SalesId(String value) implements Identifier<String> { }

  @IdDefinition(algorithm = IdAlgorithm.SEGMENT, namespace = "order", businessKey = "seq")
  private record SeqId(Long value) implements Identifier<Long> { }

  @IdDefinition(algorithm = IdAlgorithm.SEGMENT, namespace = "shr", businessKey = "seq",
      sequenceKeyFormat = "shr:seq")
  private record RawA(String value) implements Identifier<String> { }

  @IdDefinition(algorithm = IdAlgorithm.SEGMENT, namespace = "shr", businessKey = "seq",
      sequenceKeyFormat = "shr:seq")
  private record RawB(String value) implements Identifier<String> { }

  private SegmentIdStrategy newStrategy(Map<String, TemporarySegmentDefinition> temporary,
                                        List<IdDescriptor> declared) {
    source = new SegmentIdSource(new TestAllocators.Counting());
    return strategy = new SegmentIdStrategy(source, 10, CLOCK, temporary, declared);
  }

  @Test
  void generateDeclaredStringIdAppliesFormatTokensAndPrefix() {
    SegmentIdStrategy segmentStrategy = newStrategy(Map.of(),
        List.of(TestDescriptors.from(SalesId.class, String.class)));
    IdDescriptor descriptor = TestDescriptors.from(SalesId.class, String.class);

    assertThat(segmentStrategy.generate(descriptor, "SH")).isEqualTo("ORD-20261125-SH-000001");
    assertThat(segmentStrategy.generate(descriptor, "SH")).isEqualTo("ORD-20261125-SH-000002");
  }

  @Test
  void generateDeclaredLongIdReturnsRawSequence() {
    SegmentIdStrategy segmentStrategy = newStrategy(Map.of(),
        List.of(TestDescriptors.from(SeqId.class, Long.class)));
    IdDescriptor descriptor = TestDescriptors.from(SeqId.class, Long.class);

    assertThat(segmentStrategy.generate(descriptor, null)).isEqualTo(1L);
    assertThat(segmentStrategy.generate(descriptor, null)).isEqualTo(2L);
  }

  @Test
  void generateTemporaryUsesConfiguredDefinitionAndSharesItsSequence() {
    SegmentIdStrategy segmentStrategy = newStrategy(
        Map.of("PAYMENT", new TemporarySegmentDefinition(
            "annuity", "payment", "PAY%d_%s", "PAYMENT_%d", "yyyyMMdd", 8)),
        List.of());

    assertThat(segmentStrategy.generateTemporary("PAYMENT")).isEqualTo("PAY20261125_00000001");
    // bizType 去除首尾空白后命中同一物理序列
    assertThat(segmentStrategy.generateTemporary(" PAYMENT ")).isEqualTo("PAY20261125_00000002");
  }

  @Test
  void unknownOrBlankBusinessTypeIsRejected() {
    SegmentIdStrategy segmentStrategy = newStrategy(
        Map.of("PAYMENT", new TemporarySegmentDefinition(
            "annuity", "payment", "%s", "", "yyyyMMdd", 0)),
        List.of());

    assertThatThrownBy(() -> segmentStrategy.generateTemporary("NOPE"))
        .isInstanceOf(IdGenerationException.class);
    assertThatThrownBy(() -> segmentStrategy.generateTemporary(" "))
        .isInstanceOf(IdGenerationException.class);
    assertThatThrownBy(() -> segmentStrategy.generateTemporary(null))
        .isInstanceOf(IdGenerationException.class);
  }

  @Test
  void definitionsSharingAPhysicalSequenceKeyConsumeOneCommonSequence() {
    SegmentIdStrategy segmentStrategy = newStrategy(Map.of(), List.of(
        TestDescriptors.from(RawA.class, String.class),
        TestDescriptors.from(RawB.class, String.class)));

    // 相同 seq_key 的两个声明共享一个物理序列：第二个定义从下一个号继续，而不是重新从 1 开始。
    assertThat(segmentStrategy.generate(TestDescriptors.from(RawA.class, String.class), null))
        .isEqualTo("1");
    assertThat(segmentStrategy.generate(TestDescriptors.from(RawB.class, String.class), null))
        .isEqualTo("2");
  }

  @Test
  void constructorRejectsInvalidConfiguration() {
    assertThatNullPointerException().isThrownBy(() -> new SegmentIdStrategy(null, 10, CLOCK));
    try (SegmentIdSource local = new SegmentIdSource(new TestAllocators.Counting())) {
      assertThatThrownBy(() -> new SegmentIdStrategy(local, 0, CLOCK))
          .isInstanceOf(IdGenerationException.class);
      assertThatNullPointerException().isThrownBy(() -> new SegmentIdStrategy(local, 10, null));
    }
  }
}
