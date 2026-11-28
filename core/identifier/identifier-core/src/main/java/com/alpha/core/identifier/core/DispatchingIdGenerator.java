package com.alpha.core.identifier.core;

import com.alpha.core.identifier.api.*;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves declared definitions or dispatches temporary ID requests to an algorithm strategy.
 */
public final class DispatchingIdGenerator implements IdGenerator {
  private final IdDefinitionRegistry registry;
  private final Map<IdAlgorithm, IdStrategy> strategies;

  public DispatchingIdGenerator(IdDefinitionRegistry registry, List<IdStrategy> strategies) {
    this.registry = Objects.requireNonNull(registry, "registry");
    EnumMap<IdAlgorithm, IdStrategy> map = new EnumMap<>(IdAlgorithm.class);
    for (IdStrategy strategy : strategies) {
      IdStrategy previous = map.putIfAbsent(strategy.algorithm(), strategy);
      if (previous != null) {
        throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
            .withLogDetail("检测到重复的 IdStrategy 实现")
            .withContext("algorithm", strategy.algorithm())
            .withContext("existingStrategy", previous.getClass().getName())
            .withContext("duplicateStrategy", strategy.getClass().getName());
      }
    }
    this.strategies = Map.copyOf(map);
  }

  @Override
  public <T> T nextId(Class<T> idClass, String prefix) {
    IdDescriptor definition = registry.require(idClass);
    IdStrategy strategy = requireStrategy(definition.algorithm(), idClass.getName());
    Object value = strategy.generate(definition, prefix);
    return idClass.cast(definition.wrap(value));
  }

  @Override
  public String nextId(IdAlgorithm algorithm) {
    Objects.requireNonNull(algorithm, "algorithm");
    if (algorithm != IdAlgorithm.ULID && algorithm != IdAlgorithm.UUID_V7) {
      throw new IdGenerationException(IdErrors.ID_TEMPORARY_GENERATION_UNSUPPORTED)
          .withLogDetail("无参数 nextId(algorithm) 仅支持 ULID 或 UUID_V7")
          .withContext("algorithm", algorithm);
    }
    return requireStrategy(algorithm, "temporary").generateTemporary();
  }

  @Override
  public String nextId(IdAlgorithm algorithm, String bizType) {
    Objects.requireNonNull(algorithm, "algorithm");
    if (algorithm != IdAlgorithm.SEGMENT || bizType == null || bizType.isBlank()) {
      throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
          .withLogDetail("临时业务号生成仅支持 SEGMENT 算法且 bizType 不能为空")
          .withContext("algorithm", algorithm)
          .withContext("bizType", bizType);
    }
    return requireStrategy(algorithm, "temporary:" + bizType).generateTemporary(bizType);
  }

  private IdStrategy requireStrategy(IdAlgorithm algorithm, String target) {
    IdStrategy strategy = strategies.get(algorithm);
    if (strategy == null) {
      throw new IdGenerationException(IdErrors.ID_STRATEGY_MISSING)
          .withLogDetail("未找到对应算法的 IdStrategy Bean，请检查是否已引入对应可选依赖并启用自动装配")
          .withContext("algorithm", algorithm)
          .withContext("target", target);
    }
    return strategy;
  }
}
