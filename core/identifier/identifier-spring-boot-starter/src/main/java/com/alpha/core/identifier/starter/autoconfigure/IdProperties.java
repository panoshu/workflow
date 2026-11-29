package com.alpha.core.identifier.starter.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "identifier")
public record IdProperties(List<String> scanPackages) {

  public IdProperties {
    scanPackages = scanPackages == null ? List.of() : List.copyOf(scanPackages);
  }
}
