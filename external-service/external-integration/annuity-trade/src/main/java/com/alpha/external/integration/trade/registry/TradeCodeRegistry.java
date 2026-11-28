package com.alpha.external.integration.trade.registry;

import com.alpha.external.integration.trade.api.TradeEndpoint;
import com.alpha.external.integration.trade.api.TradeRequest;
import com.alpha.external.integration.trade.config.ExternalTradeProperties;
import com.alpha.external.integration.trade.protocol.TradeRootResponse;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.ResolvableType;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import java.util.*;

/**
 * 启动时扫描 @TradeEndpoint，校验请求/响应 DTO 配对，并建立不可变索引。
 * 运行时只进行 Map 查询，不再读取注解或扫描 classpath。
 */
@Component
public class TradeCodeRegistry implements InitializingBean {

  private final List<String> basePackages;
  private final ObjectMapper objectMapper;
  private final boolean failOnEmpty;

  private volatile Map<String, TradeDefinition> definitionsByCode = Map.of();
  private volatile Map<Class<?>, TradeDefinition> definitionsByRequestType = Map.of();

  @Autowired
  public TradeCodeRegistry(ExternalTradeProperties properties, ObjectMapper objectMapper) {
    this(properties.dtoScanBasePackages(), objectMapper, properties.failOnEmptyScan());
  }

  /**
   * 便捷构造器，供单元测试按指定包路径与空扫描策略独立实例化。
   */
  public TradeCodeRegistry(List<String> basePackages, ObjectMapper objectMapper, boolean failOnEmpty) {
    this.basePackages = List.copyOf(Objects.requireNonNull(basePackages, "basePackages must not be null"));
    this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    this.failOnEmpty = failOnEmpty;
  }

  private static void register(Map<String, MutableDefinition> definitions, Class<?> dtoClass) {
    TradeEndpoint annotation = dtoClass.getAnnotation(TradeEndpoint.class);
    if (annotation == null) {
      return;
    }
    String code = annotation.code();
    if (code == null || code.isBlank()) {
      throw new IllegalStateException("@TradeEndpoint code must not be blank: " + dtoClass.getName());
    }

    MutableDefinition definition = definitions.computeIfAbsent(code, ignored -> new MutableDefinition());
    switch (annotation.type()) {
      case REQUEST -> {
        if (definition.requestType != null) {
          throw duplicate(code, annotation.type(), definition.requestType, dtoClass);
        }
        if (!TradeRequest.class.isAssignableFrom(dtoClass)) {
          throw new IllegalStateException("REQUEST DTO must implement TradeRequest<R>: " + dtoClass.getName());
        }
        definition.requestType = dtoClass;
      }
      case RESPONSE -> {
        if (definition.responseType != null) {
          throw duplicate(code, annotation.type(), definition.responseType, dtoClass);
        }
        definition.responseType = dtoClass;
      }
    }
  }

  private static Class<?> resolveResponseType(Class<?> requestType) {
    ResolvableType tradeRequest = ResolvableType.forClass(requestType).as(TradeRequest.class);
    Class<?> responseType = tradeRequest.getGeneric(0).resolve();
    if (responseType == null || responseType == Object.class) {
      throw new IllegalStateException("Cannot resolve TradeRequest<R> response type for: " + requestType.getName());
    }
    return responseType;
  }

  @SuppressWarnings("unchecked")
  private static Class<? extends TradeRequest<?>> asTradeRequestType(Class<?> type) {
    return (Class<? extends TradeRequest<?>>) type;
  }

  private static IllegalStateException duplicate(
      String code, TradeEndpoint.Type type, Class<?> first, Class<?> second
  ) {
    return new IllegalStateException(
        "Duplicate " + type + " DTO for TradeEndpoint " + code
            + ": " + first.getName() + " and " + second.getName()
    );
  }

  @Override
  public void afterPropertiesSet() {
    Map<String, MutableDefinition> discovered = new HashMap<>();
    Set<String> scannedClassNames = new HashSet<>();

    ClassPathScanningCandidateComponentProvider scanner =
        new ClassPathScanningCandidateComponentProvider(false) {
          @Override
          protected boolean isCandidateComponent(
              org.springframework.beans.factory.annotation.AnnotatedBeanDefinition beanDefinition) {
            return beanDefinition.getMetadata().isIndependent()
                && beanDefinition.getMetadata().isConcrete();
          }
        };
    scanner.addIncludeFilter(new AnnotationTypeFilter(TradeEndpoint.class));

    for (String basePackage : basePackages) {
      if (basePackage.isBlank()) {
        continue;
      }
      scanner.findCandidateComponents(basePackage.trim()).forEach(beanDefinition -> {
        String className = beanDefinition.getBeanClassName();
        if (className == null || !scannedClassNames.add(className)) {
          return;
        }
        try {
          Class<?> dtoClass = ClassUtils.forName(className, ClassUtils.getDefaultClassLoader());
          register(discovered, dtoClass);
        } catch (ClassNotFoundException | LinkageError ex) {
          throw new IllegalStateException("Cannot load trade DTO: " + className, ex);
        }
      });
    }

    if (failOnEmpty && discovered.isEmpty()) {
      throw new IllegalStateException(
          "No @TradeEndpoint DTOs discovered in basePackages: " + basePackages
      );
    }

    Map<String, TradeDefinition> byCode = new HashMap<>();
    Map<Class<?>, TradeDefinition> byRequestType = new HashMap<>();

    discovered.forEach((code, mutable) -> {
      if (mutable.requestType == null || mutable.responseType == null) {
        throw new IllegalStateException(
            "Trade " + code + " must declare exactly one REQUEST and one RESPONSE DTO"
        );
      }

      Class<?> declaredResponseType = resolveResponseType(mutable.requestType);
      if (!mutable.responseType.equals(declaredResponseType)) {
        throw new IllegalStateException(
            "Trade " + code + " response type mismatch: request declares "
                + declaredResponseType.getName()
                + ", but registered response DTO is "
                + mutable.responseType.getName()
        );
      }

      JavaType responseJavaType = objectMapper
          .getTypeFactory()
          .constructParametricType(TradeRootResponse.class, mutable.responseType);
      TradeDefinition definition = new TradeDefinition(
          code,
          asTradeRequestType(mutable.requestType),
          mutable.responseType,
          responseJavaType
      );
      byCode.put(code, definition);
      byRequestType.put(mutable.requestType, definition);
    });

    definitionsByCode = Map.copyOf(byCode);
    definitionsByRequestType = Map.copyOf(byRequestType);
  }

  public TradeDefinition getByCode(String tradeCode) {
    TradeDefinition definition = definitionsByCode.get(tradeCode);
    if (definition == null) {
      throw new IllegalArgumentException("No trade DTO definition found for TradeEndpoint: " + tradeCode);
    }
    return definition;
  }

  public TradeDefinition getByRequestType(Class<?> requestType) {
    TradeDefinition definition = definitionsByRequestType.get(requestType);
    if (definition == null) {
      throw new IllegalArgumentException("Unregistered trade request DTO: " + requestType.getName());
    }
    return definition;
  }

  public Set<String> tradeCodes() {
    return Set.copyOf(new TreeSet<>(definitionsByCode.keySet()));
  }

  private static final class MutableDefinition {
    private Class<?> requestType;
    private Class<?> responseType;
  }
}
