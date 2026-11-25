package com.alpha.core.identifier.core;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.identifier.api.IdDescriptor;
import com.alpha.core.identifier.api.IdErrors;
import com.alpha.core.identifier.api.IdGenerationException;
import com.alpha.core.identifier.api.IdStrategy;
import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** DispatchingIdGenerator 的分发契约：按算法路由、包装强类型、拒绝非法请求。 */
class DispatchingIdGeneratorContractTest {

  @IdDefinition(algorithm = IdAlgorithm.ULID)
  private record TestUlidId(String value) implements Identifier<String> { }

  @IdDefinition(algorithm = IdAlgorithm.SEGMENT, namespace = "order", businessKey = "seq")
  private record TestLongId(Long value) implements Identifier<Long> { }

  private static IdStrategy fixedStrategy(IdAlgorithm algorithm, Object value) {
    return new IdStrategy() {
      @Override
      public IdAlgorithm algorithm() {
        return algorithm;
      }

      @Override
      public Object generate(IdDescriptor definition, String prefix) {
        return value;
      }
    };
  }

  @Test
  void duplicateAlgorithmStrategiesAreRejected() {
    assertThatThrownBy(() -> new DispatchingIdGenerator(
        IdDefinitionRegistry.from(List.of()),
        List.of(fixedStrategy(IdAlgorithm.ULID, "x"), fixedStrategy(IdAlgorithm.ULID, "y"))))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_CONFIG_ERROR.code()));
  }

  @Test
  void declaredIdsRouteThroughMatchingStrategyAndWrapTheValue() {
    AtomicReference<IdDescriptor> seenDescriptor = new AtomicReference<>();
    AtomicReference<String> seenPrefix = new AtomicReference<>();
    IdStrategy ulid = new IdStrategy() {
      @Override
      public IdAlgorithm algorithm() {
        return IdAlgorithm.ULID;
      }

      @Override
      public Object generate(IdDescriptor definition, String prefix) {
        seenDescriptor.set(definition);
        seenPrefix.set(prefix);
        return "u-1";
      }
    };
    IdDefinitionRegistry registry = IdDefinitionRegistry.from(List.of(TestUlidId.class));
    DispatchingIdGenerator generator = new DispatchingIdGenerator(registry, List.of(ulid));

    assertThat(generator.nextId(TestUlidId.class, "SH")).isEqualTo(new TestUlidId("u-1"));
    assertThat(seenDescriptor.get()).isSameAs(registry.require(TestUlidId.class));
    assertThat(seenPrefix.get()).isEqualTo("SH");
  }

  @Test
  void declaredLongIdsAreWrappedFromRawSequences() {
    DispatchingIdGenerator generator = new DispatchingIdGenerator(
        IdDefinitionRegistry.from(List.of(TestLongId.class)),
        List.of(fixedStrategy(IdAlgorithm.SEGMENT, 7L)));

    assertThat(generator.nextId(TestLongId.class)).isEqualTo(new TestLongId(7L));
  }

  @Test
  void missingRegistryEntryIsRejected() {
    DispatchingIdGenerator generator = new DispatchingIdGenerator(
        IdDefinitionRegistry.from(List.of()), List.of(fixedStrategy(IdAlgorithm.ULID, "x")));

    assertThatThrownBy(() -> generator.nextId(TestUlidId.class))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_CONFIG_ERROR.code()));
  }

  @Test
  void temporaryAndBusinessRequestsWithoutMatchingStrategyAreRejected() {
    DispatchingIdGenerator generator = new DispatchingIdGenerator(
        IdDefinitionRegistry.from(List.of()), List.of());

    assertThatThrownBy(() -> generator.nextId(IdAlgorithm.ULID))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_STRATEGY_MISSING.code()));
    assertThatThrownBy(() -> generator.nextBusinessId("ORDER"))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_STRATEGY_MISSING.code()));
  }

  @Test
  void blankBusinessTypeAndNullAlgorithmAreRejected() {
    DispatchingIdGenerator generator = new DispatchingIdGenerator(
        IdDefinitionRegistry.from(List.of()),
        List.of(fixedStrategy(IdAlgorithm.SEGMENT, "s"), fixedStrategy(IdAlgorithm.ULID, "u")));

    assertThatThrownBy(() -> generator.nextId(IdAlgorithm.SEGMENT, "  "))
        .isInstanceOfSatisfying(IdGenerationException.class,
            e -> assertThat(e.code()).isEqualTo(IdErrors.ID_CONFIG_ERROR.code()));
    assertThatNullPointerException().isThrownBy(() -> generator.nextId((IdAlgorithm) null));
    assertThatNullPointerException().isThrownBy(() -> generator.nextId((IdAlgorithm) null, "ORDER"));
  }
}
