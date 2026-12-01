package com.alpha.kernel.infrastructure.profile;

import com.alpha.core.cache.api.CacheClient;
import com.alpha.kernel.application.profile.ProcessProfile;
import com.alpha.kernel.domain.model.KernelEnums;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Repository;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

@Repository
public class YamlProcessProfileRepository implements ProcessProfile.Repository {

  private final String locationPattern;
  private final CacheClient cacheClient;
  private final ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());
  private final List<ProcessProfile> profiles = new ArrayList<>();

  public YamlProcessProfileRepository(
      @Value("${alpha.kernel.profiles-location:classpath*:process-profiles/*.yml}") String locationPattern,
      ObjectProvider<CacheClient> cacheClientProvider) {
    this.locationPattern = locationPattern;
    this.cacheClient = cacheClientProvider.getIfAvailable();
  }

  @PostConstruct
  public void loadAll() throws Exception {
    Resource[] resources = new PathMatchingResourcePatternResolver().getResources(locationPattern);
    for (Resource r : resources) {
      try (InputStream in = r.getInputStream()) {
        profiles.add(yamlMapper.readValue(in, ProcessProfile.class));
      }
    }
  }

  @Override
  public ProcessProfile resolve(
      String bizType, String customerCode, String productCode,
      String planCode, KernelEnums.OperationMode mode, String accountManagerCode) {
    String cacheKey = String.join("|",
        nullSafe(bizType), nullSafe(customerCode), nullSafe(productCode),
        nullSafe(planCode), mode == null ? "" : mode.name(), nullSafe(accountManagerCode));
    if (cacheClient != null) {
      return cacheClient.getOrLoad("process-profile", cacheKey, ProcessProfile.class,
          () -> matchBest(bizType, customerCode, productCode, planCode, mode, accountManagerCode));
    }
    return matchBest(bizType, customerCode, productCode, planCode, mode, accountManagerCode);
  }

  private ProcessProfile matchBest(
      String bizType, String customerCode, String productCode,
      String planCode, KernelEnums.OperationMode mode, String accountManagerCode) {
    return profiles.stream()
        .filter(p -> Objects.equals(p.bizType(), bizType))
        .filter(p -> matches(p.customerCode(), customerCode))
        .filter(p -> matches(p.productCode(), productCode))
        .filter(p -> matches(p.planCode(), planCode))
        .filter(p -> p.operationMode() == null || p.operationMode() == mode)
        .filter(p -> matches(p.accountManagerCode(), accountManagerCode))
        .max(Comparator.comparingInt(this::specificityScore))
        .orElseGet(() -> new ProcessProfile(
            bizType + ":FALLBACK", bizType, null, null, null, null, null,
            List.of("FORM_PARSE", "EXTERNAL_VALIDATE", "MATERIAL_COLLECT", "SUBMIT_EXTERNAL"),
            "enterprise-annuity-enroll-template",
            new ProcessProfile.ApprovalConfig(false, List.of()),
            java.util.Map.of()));
  }

  private boolean matches(String ruleVal, String actual) {
    return ruleVal == null || ruleVal.isBlank() || "*".equals(ruleVal) || ruleVal.equals(actual);
  }

  private int specificityScore(ProcessProfile p) {
    int score = 0;
    if (isSpecific(p.customerCode())) score += 1;
    if (isSpecific(p.productCode())) score += 2;
    if (isSpecific(p.planCode())) score += 4;
    if (p.operationMode() != null) score += 2;
    if (isSpecific(p.accountManagerCode())) score += 2;
    return score;
  }

  private boolean isSpecific(String v) {
    return v != null && !v.isBlank() && !"*".equals(v);
  }

  public List<ProcessProfile> yamlProfiles() {
    return java.util.List.copyOf(profiles);
  }

  private String nullSafe(String v) {
    return v == null ? "" : v;
  }
}
