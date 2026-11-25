package com.alpha.core.identifier.api;

import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.Test;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import static org.assertj.core.api.Assertions.assertThat;

/** @IdDefinition 注解契约：运行时可见、仅标注类型、默认值与覆盖行为。 */
class IdDefinitionTest {

  @IdDefinition(algorithm = IdAlgorithm.SEGMENT)
  private record Defaults(String value) implements Identifier<String> { }

  @IdDefinition(algorithm = IdAlgorithm.ULID, namespace = "ns", businessKey = "bk",
      format = "F%s", sequenceKeyFormat = "K%d", datePattern = "yyyy", sequenceLength = 6)
  private record Explicit(String value) implements Identifier<String> { }

  @Test
  void annotationIsRetainedAtRuntimeAndTargetsTypesOnly() {
    assertThat(Defaults.class.getAnnotation(IdDefinition.class)).isNotNull();
    assertThat(IdDefinition.class.getAnnotation(Retention.class).value())
        .isEqualTo(RetentionPolicy.RUNTIME);
    assertThat(IdDefinition.class.getAnnotation(Target.class).value())
        .containsExactly(ElementType.TYPE);
    assertThat(IdDefinition.class.getAnnotation(Documented.class)).isNotNull();
  }

  @Test
  void defaultsFollowTheDocumentedContract() {
    IdDefinition annotation = Defaults.class.getAnnotation(IdDefinition.class);

    assertThat(annotation.algorithm()).isEqualTo(IdAlgorithm.SEGMENT);
    assertThat(annotation.namespace()).isEmpty();
    assertThat(annotation.businessKey()).isEmpty();
    assertThat(annotation.format()).isEmpty();
    assertThat(annotation.sequenceKeyFormat()).isEmpty();
    assertThat(annotation.datePattern()).isEqualTo("yyyyMMdd");
    assertThat(annotation.sequenceLength()).isZero();
  }

  @Test
  void explicitValuesOverrideDefaultsAndAlgorithmIsMandatory() throws NoSuchMethodException {
    IdDefinition annotation = Explicit.class.getAnnotation(IdDefinition.class);

    assertThat(annotation.algorithm()).isEqualTo(IdAlgorithm.ULID);
    assertThat(annotation.namespace()).isEqualTo("ns");
    assertThat(annotation.businessKey()).isEqualTo("bk");
    assertThat(annotation.format()).isEqualTo("F%s");
    assertThat(annotation.sequenceKeyFormat()).isEqualTo("K%d");
    assertThat(annotation.datePattern()).isEqualTo("yyyy");
    assertThat(annotation.sequenceLength()).isEqualTo(6);

    assertThat(IdDefinition.class.getDeclaredMethod("algorithm").getDefaultValue()).isNull();
  }
}
