package com.alpha.file.infrastructure.parser;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Repository;

import java.io.InputStream;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class YamlFormParseProfileRepository {

  private final String locationPattern;
  private final ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());
  private final Map<String, FormParseProfile> profilesByKey = new ConcurrentHashMap<>();

  public YamlFormParseProfileRepository(
      @Value("${file.parse.profiles-location:classpath*:form-profiles/*.yml}") String locationPattern) {
    this.locationPattern = locationPattern;
  }

  @PostConstruct
  public void loadAll() throws Exception {
    Resource[] resources = new PathMatchingResourcePatternResolver().getResources(locationPattern);
    for (Resource res : resources) {
      try (InputStream in = res.getInputStream()) {
        FormParseProfile profile = yamlMapper.readValue(in, FormParseProfile.class);
        profilesByKey.put(profile.profileKey(), profile);
      }
    }
  }

  public Optional<FormParseProfile> resolve(String bizType, Map<String, String> bizContext) {
    if (bizContext != null && bizContext.containsKey("customerCode")) {
      String exactKey = bizType + ":" + bizContext.get("customerCode");
      if (profilesByKey.containsKey(exactKey)) {
        return Optional.of(profilesByKey.get(exactKey));
      }
    }
    return Optional.ofNullable(profilesByKey.get(bizType + ":DEFAULT"));
  }

  public Collection<FormParseProfile> yamlProfiles() {
    return profilesByKey.values();
  }
}
