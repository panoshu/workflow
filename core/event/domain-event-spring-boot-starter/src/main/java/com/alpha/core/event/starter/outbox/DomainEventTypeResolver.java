package com.alpha.core.event.starter.outbox;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.domain.event.DomainEventType;
import org.springframework.util.StringUtils;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class DomainEventTypeResolver {

  private final Map<String, Class<? extends DomainEvent>> nameToClass = new ConcurrentHashMap<>();
  private final Map<Class<? extends DomainEvent>, String> classToName = new ConcurrentHashMap<>();

  public DomainEventTypeResolver(Map<String, Class<? extends DomainEvent>> initialMappings) {
    if (initialMappings != null) {
      initialMappings.forEach(this::register);
    }
  }

  public void register(String logicalName, Class<? extends DomainEvent> eventClass) {
    if (StringUtils.hasText(logicalName) && eventClass != null) {
      nameToClass.put(logicalName, eventClass);
      classToName.put(eventClass, logicalName);
    }
  }

  public String resolveTypeName(DomainEvent event) {
    Class<? extends DomainEvent> clazz = event.getClass();
    return classToName.computeIfAbsent(
        clazz,
        c -> {
          DomainEventType annotation = c.getAnnotation(DomainEventType.class);
          if (annotation != null && StringUtils.hasText(annotation.value())) {
            String alias = annotation.value();
            nameToClass.putIfAbsent(alias, c);
            return alias;
          }
          return c.getName();
        });
  }

  public Class<? extends DomainEvent> resolveEventClass(String typeName)
      throws ClassNotFoundException {
    Class<? extends DomainEvent> mapped = nameToClass.get(typeName);
    if (mapped != null) {
      return mapped;
    }
    Class<?> loaded = Class.forName(typeName);
    if (!DomainEvent.class.isAssignableFrom(loaded)) {
      throw new IllegalArgumentException("类型未实现 DomainEvent 接口: " + typeName);
    }
    Class<? extends DomainEvent> eventClass = loaded.asSubclass(DomainEvent.class);
    nameToClass.putIfAbsent(typeName, eventClass);
    return eventClass;
  }
}
