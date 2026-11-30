package com.alpha.core.cache.starter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;
import java.util.Map;

@ConfigurationProperties(prefix = "alpha.cache")
public record CacheProperties(
    @DefaultValue("true") boolean enabled,
    @DefaultValue("default") String defaultArea,
    @DefaultValue List<String> allowPackages,
    @DefaultValue Map<String, CacheSpec> definitions) {

  public enum Mode {
    LOCAL,
    REMOTE,
    BOTH
  }

  public record CacheSpec(
      @DefaultValue("default") String area,
      @DefaultValue("LOCAL") Mode mode,
      @DefaultValue("300") long expireSeconds,
      @DefaultValue("0") long localExpireSeconds,
      @DefaultValue("1000") int localLimit,
      @DefaultValue("true") boolean syncLocal,
      @DefaultValue("false") boolean cacheNullValue) {
  }
}
