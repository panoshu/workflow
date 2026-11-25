package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.identifier.api.IdDescriptor;
import com.alpha.core.identifier.api.IdGenerationException;
import com.alpha.core.identifier.api.IdErrors;
import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SegmentDefinitionTest {

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  private record UlidBackedId(String value) implements Identifier<String> { }

  @Test
  void namespaceAndBusinessKeyAreTrimmed() {
    SegmentDefinition definition =
        new SegmentDefinition(" order ", " sales ", "%s", "", "yyyyMMdd", 0);
    assertThat(definition.namespace()).isEqualTo("order");
    assertThat(definition.businessKey()).isEqualTo("sales");
  }

  @Test
  void blankNamespaceOrBusinessKeyOrNegativeLengthIsRejected() {
    assertThatThrownBy(() -> new SegmentDefinition(" ", "sales", "%s", "", "yyyyMMdd", 0))
        .isInstanceOf(IdGenerationException.class);
    assertThatThrownBy(() -> new SegmentDefinition("order", "", "%s", "", "yyyyMMdd", 0))
        .isInstanceOf(IdGenerationException.class);
    assertThatThrownBy(() -> new SegmentDefinition("order", "sales", "%s", "", "yyyyMMdd", -1))
        .isInstanceOf(IdGenerationException.class);
  }

  @Test
  void unknownTokensAndTrailingPercentAreRejected() {
    assertThatThrownBy(() -> new SegmentDefinition("order", "sales", "ORD-%x-%s", "", "yyyyMMdd", 0))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_FORMAT_ERROR.code()));
    assertThatThrownBy(() -> new SegmentDefinition("order", "sales", "ORD-%", "", "yyyyMMdd", 0))
        .isInstanceOf(IdGenerationException.class);
  }

  @Test
  void formatWithoutSequenceTokenIsRejected() {
    assertThatThrownBy(() -> new SegmentDefinition("order", "sales", "ORD-%d-", "", "yyyyMMdd", 0))
        .isInstanceOf(IdGenerationException.class);
  }

  @Test
  void sequenceTokenInPhysicalKeyTemplateIsRejected() {
    assertThatThrownBy(
        () -> new SegmentDefinition("order", "sales", "%s", "order:sales:%s", "yyyyMMdd", 0))
        .isInstanceOf(IdGenerationException.class);
  }

  @Test
  void invalidDatePatternIsRejected() {
    // "~" 是 DateTimeFormatter 未定义的模式字母，ofPattern 阶段即抛异常
    assertThatThrownBy(
        () -> new SegmentDefinition("order", "sales", "ORD-%d-%s", "order:sales:%d", "~bad", 0))
        .isInstanceOf(IdGenerationException.class);
  }

  @Test
  void fromRejectsNonSegmentDescriptor() {
    IdDescriptor ulidDescriptor = TestDescriptors.from(UlidBackedId.class, String.class);
    assertThatThrownBy(() -> SegmentDefinition.from(ulidDescriptor))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_CONFIG_ERROR.code()));
  }
}
