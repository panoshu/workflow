package com.alpha.core.identifier.api;

import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * IdGenerator / IdStrategy 接口默认方法的委托与拒绝行为。
 */
class IdDefaultMethodsTest {

  @Test
  void nextIdWithoutPrefixDelegatesWithNullPrefix() {
    RecordingGenerator generator = new RecordingGenerator();

    generator.nextId(TestId.class);

    assertThat(generator.seenClass).isEqualTo(TestId.class);
    assertThat(generator.seenPrefix).isNull();
  }

  @Test
  void nextBusinessIdDelegatesToSegmentAlgorithm() {
    RecordingGenerator generator = new RecordingGenerator();

    assertThat(generator.nextBusinessId("ORDER")).isEqualTo("business");
    assertThat(generator.seenAlgorithm).isEqualTo(IdAlgorithm.SEGMENT);
    assertThat(generator.seenBizType).isEqualTo("ORDER");
  }

  @Test
  void temporaryGenerationIsUnsupportedByDefault() {
    IdStrategy strategy = new MinimalStrategy();

    assertThatThrownBy(() -> strategy.generateTemporary())
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code())
                .isEqualTo(IdErrors.ID_TEMPORARY_GENERATION_UNSUPPORTED.code()));
    assertThatThrownBy(() -> strategy.generateTemporary("ORDER"))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code())
                .isEqualTo(IdErrors.ID_TEMPORARY_GENERATION_UNSUPPORTED.code()));
  }

  @Test
  void temporaryGenerationCanBeOverriddenByStrategies() {
    IdStrategy strategy = new MinimalStrategy() {
      @Override
      public String generateTemporary() {
        return "temporary";
      }

      @Override
      public String generateTemporary(String bizType) {
        return "business-" + bizType;
      }
    };

    assertThat(strategy.generateTemporary()).isEqualTo("temporary");
    assertThat(strategy.generateTemporary("ORDER")).isEqualTo("business-ORDER");
  }

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  private record TestId(String value) implements Identifier<String> {
  }

  private static class RecordingGenerator implements IdGenerator {
    private Class<?> seenClass;
    private String seenPrefix;
    private IdAlgorithm seenAlgorithm;
    private String seenBizType;

    @Override
    public <T> T nextId(Class<T> idClass, String prefix) {
      seenClass = idClass;
      seenPrefix = prefix;
      return null;
    }

    @Override
    public String nextId(IdAlgorithm algorithm) {
      seenAlgorithm = algorithm;
      return "temporary";
    }

    @Override
    public String nextId(IdAlgorithm algorithm, String bizType) {
      seenAlgorithm = algorithm;
      seenBizType = bizType;
      return "business";
    }
  }

  private static class MinimalStrategy implements IdStrategy {
    @Override
    public IdAlgorithm algorithm() {
      return IdAlgorithm.ULID;
    }

    @Override
    public Object generate(IdDescriptor definition, String prefix) {
      return "generated";
    }
  }
}
