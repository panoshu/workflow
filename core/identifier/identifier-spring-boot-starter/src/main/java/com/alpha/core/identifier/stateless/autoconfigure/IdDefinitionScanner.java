package com.alpha.core.identifier.stateless.autoconfigure;

import com.alpha.core.identifier.api.IdDefinition;
import com.alpha.core.identifier.core.IdDefinitionRegistry;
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

  static List<Class<?>> scan(List<String> packages) {
    Set<Class<?>> types = new LinkedHashSet<>();

    if (packages == null || packages.isEmpty()) {
      return List.of();
    }

    var scanner = new ClassPathScanningCandidateComponentProvider(false);
    scanner.addIncludeFilter(new AnnotationTypeFilter(IdDefinition.class));

    for (String basePackage : packages) {
      if (basePackage == null || basePackage.isBlank()) {
        continue;
      }

      scanner.findCandidateComponents(basePackage).forEach(candidate -> {
        String className = candidate.getBeanClassName();
        if (className != null) {
          types.add(ClassUtils.resolveClassName(
              className,
              ClassUtils.getDefaultClassLoader()
          ));
        }
      });
    }

    if (types.isEmpty()) {
      throw new IllegalStateException(
          "foundation.id.scan-packages 配置了 " + packages
              + "，但未扫描到任何 @IdDefinition 类型；请检查包名。"
      );
    }

    return new ArrayList<>(types);
  }
}
