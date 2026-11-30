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

  static List<Class<?>> scan(List<String> basePackages, boolean failOnEmpty, ClassLoader classLoader) {
    if (basePackages == null || basePackages.isEmpty()) {
      return List.of();
    }

    ClassLoader targetClassLoader =
        classLoader != null ? classLoader : ClassUtils.getDefaultClassLoader();

    var scanner =
        new ClassPathScanningCandidateComponentProvider(false) {
          @Override
          protected boolean isCandidateComponent(AnnotatedBeanDefinition beanDefinition) {
            // 只扫描独立的具体类或 record，自动过滤接口与抽象基类
            return beanDefinition.getMetadata().isIndependent()
                && beanDefinition.getMetadata().isConcrete();
          }
        };
    scanner.addIncludeFilter(new AnnotationTypeFilter(IdDefinition.class));

    Set<Class<?>> discovered = new LinkedHashSet<>();
    for (String basePackage : basePackages) {
      if (basePackage == null || basePackage.isBlank()) {
        continue;
      }
      scanner
          .findCandidateComponents(basePackage.trim())
          .forEach(
              candidate -> {
                String className = candidate.getBeanClassName();
                if (className != null) {
                  discovered.add(ClassUtils.resolveClassName(className, targetClassLoader));
                }
              });
    }

    if (discovered.isEmpty() && failOnEmpty) {
      throw new IllegalStateException(
          "identifier.scan-packages 显式配置了 " + basePackages + "，但未扫描到任何 @IdDefinition 具体类型；请检查包名是否正确。");
    }

    return new ArrayList<>(discovered);
  }
}
