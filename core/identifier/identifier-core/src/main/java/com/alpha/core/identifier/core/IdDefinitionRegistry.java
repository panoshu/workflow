package com.alpha.core.identifier.core;

import com.alpha.core.identifier.api.*;
import com.alpha.core.types.Identifier;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry keyed by the Java ID type.
 */
public final class IdDefinitionRegistry {
  private final Map<Class<?>, IdDescriptor> definitions = new ConcurrentHashMap<>();

  public static IdDefinitionRegistry from(Collection<Class<?>> types) {
    IdDefinitionRegistry registry = new IdDefinitionRegistry();
    for (Class<?> type : types) {
      registry.register(type);
    }
    return registry;
  }

  /**
   * 递归解析类或父接口链上的 Identifier<T> 泛型实参（支持多级接口继承，如 BizId extends Identifier<String>）。
   */
  private static Class<?> resolveIdentifierValueType(Class<?> targetClass) {
    Class<?> resolved = findIdentifierTypeArg(targetClass);
    if (resolved == String.class || resolved == Long.class || resolved == long.class) {
      return resolved;
    }
    throw new IdGenerationException(IdErrors.ID_TYPE_ERROR)
        .withLogDetail("无法解析有效的 Identifier<String|Long> 泛型实参")
        .withContext("idClass", targetClass.getName())
        .withContext("resolvedType", resolved != null ? resolved.getName() : "unknown");
  }

  private static Class<?> findIdentifierTypeArg(Class<?> current) {
    if (current == null || current == Object.class) {
      return null;
    }
    for (Type it : current.getGenericInterfaces()) {
      if (it instanceof ParameterizedType p && p.getRawType() == Identifier.class) {
        Type arg = p.getActualTypeArguments()[0];
        if (arg instanceof Class<?> clazz) {
          return clazz;
        }
      }
      if (it instanceof Class<?> superInterface) {
        Class<?> found = findIdentifierTypeArg(superInterface);
        if (found != null) {
          return found;
        }
      } else if (it instanceof ParameterizedType p && p.getRawType() instanceof Class<?> superInterface) {
        Class<?> found = findIdentifierTypeArg(superInterface);
        if (found != null) {
          return found;
        }
      }
    }
    return findIdentifierTypeArg(current.getSuperclass());
  }

  public void register(Class<?> idClass) {
    Objects.requireNonNull(idClass, "idClass must not be null");
    String className = idClass.getName();

    IdDefinition annotation = idClass.getAnnotation(IdDefinition.class);
    if (annotation == null) {
      throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
          .withLogDetail("ID 类型缺少 @IdDefinition 注解")
          .withContext("idClass", className);
    }
    if (!Identifier.class.isAssignableFrom(idClass)) {
      throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
          .withLogDetail("标注 @IdDefinition 的类必须实现 Identifier<String> 或 Identifier<Long>")
          .withContext("idClass", className);
    }

    Class<?> valueType = resolveIdentifierValueType(idClass);
    try {
      if (idClass.isRecord() && idClass.getRecordComponents().length != 1) {
        throw new IdGenerationException(IdErrors.ID_STRUCTURE_ERROR)
            .withLogDetail("ID record 必须且只能包含 1 个组件")
            .withContext("idClass", className)
            .withContext("componentCount", idClass.getRecordComponents().length);
      }
      Constructor<?> constructor = idClass.getDeclaredConstructor(valueType);
      MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(idClass, MethodHandles.lookup());
      IdDescriptor descriptor =
          new IdDescriptor(idClass, valueType, annotation, lookup.unreflectConstructor(constructor));

      IdDescriptor old = definitions.putIfAbsent(idClass, descriptor);
      if (old != null && old.idClass() != idClass) {
        throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
            .withLogDetail("ID 类型重复注册冲突")
            .withContext("idClass", className);
      }
    } catch (NoSuchMethodException e) {
      throw new IdGenerationException(IdErrors.ID_STRUCTURE_ERROR, e)
          .withLogDetail("缺少单参数构造器 " + idClass.getSimpleName() + "(" + valueType.getSimpleName() + ")")
          .withContext("idClass", className)
          .withContext("expectedParamType", valueType.getName());
    } catch (ReflectiveOperationException e) {
      throw new IdGenerationException(IdErrors.ID_STRUCTURE_ERROR, e)
          .withLogDetail("无法获取 ID 类型构造器 MethodHandle（请确保模块访问权限或声明为 public record）")
          .withContext("idClass", className);
    }
  }

  /**
   * 获取已注册描述符；若未在启动期扫描到，尝试按需校验并懒注册（防止漏配 scan-packages 导致运行期失败）。
   */
  public IdDescriptor require(Class<?> idClass) {
    Objects.requireNonNull(idClass, "idClass must not be null");
    IdDescriptor descriptor = definitions.get(idClass);
    if (descriptor == null) {
      throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR)
          .withLogDetail("ID 类型未注册，请确认该类已标注 @IdDefinition 且位于扫描包路径下")
          .withContext("idClass", idClass.getName())
          .withContext("registeredCount", definitions.size());
    }
    return descriptor;
  }

  public boolean hasAlgorithm(IdAlgorithm algorithm) {
    return definitions.values().stream().anyMatch(d -> d.algorithm() == algorithm);
  }

  public Collection<IdDescriptor> descriptors() {
    return List.copyOf(definitions.values());
  }

  public int size() {
    return definitions.size();
  }
}
