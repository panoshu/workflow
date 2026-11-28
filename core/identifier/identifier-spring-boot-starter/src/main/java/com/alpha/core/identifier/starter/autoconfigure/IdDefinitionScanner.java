package com.alpha.core.identifier.starter.autoconfigure;

import com.alpha.core.identifier.api.IdDefinition;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class IdDefinitionScanner {

  private IdDefinitionScanner() {
  }

  static List<Class<?>> scan(List<String> packages, boolean explicitConfigured) {
    if (packages == null || packages.isEmpty()) {
      return List.of();
    }

    Set<Class<?>> types = new LinkedHashSet<>();
    var scanner =
        new ClassPathScanningCandidateComponentProvider(false) {
          @Override
          protected boolean isCandidateComponent(AnnotatedBeanDefinition beanDefinition) {
            // 仅扫描独立具体类/record，排除接口与抽象类
            return beanDefinition.getMetadata().isIndependent()
                && beanDefinition.getMetadata().isConcrete();
          }
        };
    scanner.addIncludeFilter(new AnnotationTypeFilter(IdDefinition.class));

    for (String basePackage : packages) {
      if (basePackage == null || basePackage.isBlank()) {
        continue;
      }
      scanner
          .findCandidateComponents(basePackage.trim())
          .forEach(
              candidate -> {
                String className = candidate.getBeanClassName();
                if (className != null) {
                  types.add(
                      ClassUtils.resolveClassName(className, ClassUtils.getDefaultClassLoader()));
                }
              });
    }

    if (types.isEmpty() && explicitConfigured) {
      throw new IllegalStateException(
          "identifier.scan-packages 显式配置了 " + packages + "，但未扫描到任何 @IdDefinition 具体类型；请检查包名。");
    }

    return new ArrayList<>(types);
  }
}
