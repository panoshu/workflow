package com.alpha.core.identifier.core;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.identifier.api.IdErrors;
import com.alpha.core.identifier.api.IdGenerationException;
import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * IdDefinitionRegistry 注册期校验：非法声明必须尽早失败并给出对应错误码。
 */
class IdDefinitionRegistryValidationTest {

  @Test
  void missingAnnotationOrMissingIdentifierContractIsRejected() {
    IdDefinitionRegistry registry = new IdDefinitionRegistry();
    assertThatThrownBy(() -> registry.register(NotAnnotated.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_CONFIG_ERROR.code()));
    assertThatThrownBy(() -> registry.register(NotIdentifier.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_CONFIG_ERROR.code()));
  }

  @Test
  void structuralProblemsAreRejectedWithStructureError() {
    IdDefinitionRegistry registry = new IdDefinitionRegistry();
    assertThatThrownBy(() -> registry.register(TwoComponents.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_STRUCTURE_ERROR.code()));
    assertThatThrownBy(() -> registry.register(MissingValueConstructor.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_STRUCTURE_ERROR.code()));
  }

  @Test
  void unsupportedValueTypesAreRejectedWithTypeError() {
    IdDefinitionRegistry registry = new IdDefinitionRegistry();
    assertThatThrownBy(() -> registry.register(UnsupportedValueType.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_TYPE_ERROR.code()));
    // ULID/UUID 只允许 String 底层值
    assertThatThrownBy(() -> registry.register(LongBackedUlid.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_TYPE_ERROR.code()));
  }

  @Test
  void segmentSpecificSettingsOnNonSegmentAlgorithmAreRejected() {
    IdDefinitionRegistry registry = new IdDefinitionRegistry();
    assertThatThrownBy(() -> registry.register(FormattedUlid.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_FORMAT_ERROR.code()));
  }

  @Test
  void reRegisteringSameClassIsIdempotentAndRequireUnknownFails() {
    IdDefinitionRegistry registry = new IdDefinitionRegistry();
    registry.register(TestUlidId.class);
    registry.register(TestUlidId.class);
    assertThat(registry.size()).isEqualTo(1);

    assertThatThrownBy(() -> registry.require(OtherId.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_CONFIG_ERROR.code()));
  }

  @Test
  void descriptorsSnapshotIsStableAcrossLaterRegistrations() {
    IdDefinitionRegistry registry = new IdDefinitionRegistry();
    registry.register(TestUlidId.class);
    List<?> snapshot = List.copyOf(registry.descriptors());
    registry.register(OtherId.class);
    assertThat(snapshot).hasSize(1);
    assertThat(registry.descriptors()).hasSize(2);
    assertThat(registry.hasAlgorithm(IdAlgorithm.SEGMENT)).isTrue();
  }

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  private record TestUlidId(String value) implements Identifier<String> {
  }

  @IdDefinition(algorithm = IdAlgorithm.SEGMENT, namespace = "order", businessKey = "seq")
  private record OtherId(String value) implements Identifier<String> {
  }

  static class NotAnnotated implements Identifier<String> {
    @Override
    public String value() {
      return "";
    }
  }

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  static class NotIdentifier {
  }

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  record TwoComponents(String a, String b) implements Identifier<String> {
    @Override
    public String value() {
      return a;
    }
  }

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  static class MissingValueConstructor implements Identifier<String> {
    MissingValueConstructor(int x) {
    }

    @Override
    public String value() {
      return "";
    }
  }

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  static class UnsupportedValueType implements Identifier<java.math.BigDecimal> {
    @Override
    public java.math.BigDecimal value() {
      return java.math.BigDecimal.ONE;
    }
  }

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  record LongBackedUlid(Long value) implements Identifier<Long> {
  }

  @IdDefinition(algorithm = IdAlgorithm.ULID, format = "X%s")
  record FormattedUlid(String value) implements Identifier<String> {
  }
}
