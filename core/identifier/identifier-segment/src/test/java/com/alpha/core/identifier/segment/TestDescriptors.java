package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.identifier.api.IdDescriptor;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;

/**
 * Builds {@link IdDescriptor} instances for test-declared ID records.
 */
final class TestDescriptors {

  private TestDescriptors() {
  }

  static IdDescriptor from(Class<?> idClass, Class<?> valueType) {
    try {
      IdDefinition annotation = idClass.getAnnotation(IdDefinition.class);
      Constructor<?> constructor = idClass.getDeclaredConstructor(valueType);
      return new IdDescriptor(idClass, valueType, annotation,
          MethodHandles.privateLookupIn(idClass, MethodHandles.lookup())
              .unreflectConstructor(constructor));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("cannot build descriptor for " + idClass, e);
    }
  }
}
