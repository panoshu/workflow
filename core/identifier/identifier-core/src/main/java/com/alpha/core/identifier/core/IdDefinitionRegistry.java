package com.alpha.core.identifier.core;

import com.alpha.core.identifier.api.*;
import com.alpha.core.types.Identifier;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.Constructor;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Immutable-after-bootstrap registry keyed by the Java ID type. */
public final class IdDefinitionRegistry {
    private final Map<Class<?>, IdDescriptor> definitions = new ConcurrentHashMap<>();

    public static IdDefinitionRegistry from(Collection<Class<?>> types) {
        IdDefinitionRegistry registry = new IdDefinitionRegistry();
        for (Class<?> type : types) registry.register(type);
        return registry;
    }

    public void register(Class<?> idClass) {
        IdDefinition annotation = idClass.getAnnotation(IdDefinition.class);
        if (annotation == null || !Identifier.class.isAssignableFrom(idClass))
            throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR);
        Class<?> valueType = resolveIdentifierValueType(idClass);
        try {
            if (idClass.isRecord() && idClass.getRecordComponents().length != 1)
                throw new IdGenerationException(IdErrors.ID_STRUCTURE_ERROR);
            Constructor<?> constructor = idClass.getDeclaredConstructor(valueType);
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(idClass, MethodHandles.lookup());
            IdDescriptor descriptor = new IdDescriptor(idClass, valueType, annotation, lookup.unreflectConstructor(constructor));
            IdDescriptor old = definitions.putIfAbsent(idClass, descriptor);
            if (old != null && old.idClass() != idClass) throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR);
        } catch (IdGenerationException e) { throw e; }
        catch (ReflectiveOperationException e) { throw new IdGenerationException(IdErrors.ID_STRUCTURE_ERROR, e); }
    }

    public IdDescriptor require(Class<?> idClass) {
        IdDescriptor descriptor = definitions.get(idClass);
        if (descriptor == null) throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR);
        return descriptor;
    }

    public boolean hasAlgorithm(IdAlgorithm algorithm) {
        return definitions.values().stream().anyMatch(d -> d.algorithm() == algorithm);
    }

    /** Returns a stable snapshot of registered definitions. */
    public Collection<IdDescriptor> descriptors() { return List.copyOf(definitions.values()); }

    public int size() { return definitions.size(); }

    private static Class<?> resolveIdentifierValueType(Class<?> type) {
        for (Type it : type.getGenericInterfaces()) {
            if (it instanceof ParameterizedType p && p.getRawType() == Identifier.class) {
                Type value = p.getActualTypeArguments()[0];
                if (value == String.class || value == Long.class) return (Class<?>) value;
                if (value == long.class) return long.class;
            }
        }
        throw new IdGenerationException(IdErrors.ID_TYPE_ERROR);
    }
}
