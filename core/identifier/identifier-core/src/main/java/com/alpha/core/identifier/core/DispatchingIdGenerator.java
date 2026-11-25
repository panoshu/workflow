package com.alpha.core.identifier.core;

import com.alpha.core.identifier.api.*;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Resolves declared definitions or dispatches temporary ID requests to an algorithm strategy. */
public final class DispatchingIdGenerator implements IdGenerator {
    private final IdDefinitionRegistry registry;
    private final Map<IdAlgorithm, IdStrategy> strategies;

    public DispatchingIdGenerator(IdDefinitionRegistry registry, List<IdStrategy> strategies) {
        this.registry = Objects.requireNonNull(registry, "registry");
        EnumMap<IdAlgorithm, IdStrategy> map = new EnumMap<>(IdAlgorithm.class);
        for (IdStrategy strategy : strategies) {
            if (map.putIfAbsent(strategy.algorithm(), strategy) != null) {
                throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR);
            }
        }
        this.strategies = Map.copyOf(map);
    }

    @Override
    public <T> T nextId(Class<T> idClass, String prefix) {
        IdDescriptor definition = registry.require(idClass);
        IdStrategy strategy = requireStrategy(definition.algorithm());
        Object value = strategy.generate(definition, prefix);
        return idClass.cast(definition.wrap(value));
    }

    @Override
    public String nextId(IdAlgorithm algorithm) {
        Objects.requireNonNull(algorithm, "algorithm");
        if (algorithm != IdAlgorithm.ULID && algorithm != IdAlgorithm.UUID_V7) {
            throw new IdGenerationException(IdErrors.ID_TEMPORARY_GENERATION_UNSUPPORTED);
        }
        return requireStrategy(algorithm).generateTemporary();
    }

    @Override
    public String nextId(IdAlgorithm algorithm, String bizType) {
        Objects.requireNonNull(algorithm, "algorithm");
        if (algorithm != IdAlgorithm.SEGMENT || bizType == null || bizType.isBlank()) {
            throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR);
        }
        return requireStrategy(algorithm).generateTemporary(bizType);
    }

    private IdStrategy requireStrategy(IdAlgorithm algorithm) {
        IdStrategy strategy = strategies.get(algorithm);
        if (strategy == null) throw new IdGenerationException(IdErrors.ID_STRATEGY_MISSING);
        return strategy;
    }
}
