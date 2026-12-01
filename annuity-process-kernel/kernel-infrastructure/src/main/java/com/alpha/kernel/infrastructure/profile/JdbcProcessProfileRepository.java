package com.alpha.kernel.infrastructure.profile;

import com.alpha.core.cache.api.CacheClient;
import com.alpha.kernel.application.profile.ProcessProfile;
import com.alpha.kernel.domain.model.KernelEnums;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 数据库优先的流程与审批配置仓储：
 * 1. 按 alpha.kernel.profile.owned-biz-types 隔离本服务管理的数据范围；
 * 2. 启动时同步 YAML 种子到 t_annuity_process_profile 并预热 JetCache process-profile 缓存；
 * 3. 更新/删除时先写库再广播失效集群缓存（ALL:<serviceName>），保障多实例一致性。
 */
@Primary
@Repository
public class JdbcProcessProfileRepository extends YamlProcessProfileRepository {

  private static final Logger log = LoggerFactory.getLogger(JdbcProcessProfileRepository.class);
  private static final String CACHE_NAME = "process-profile";

  private final JdbcClient jdbc;
  private final ObjectMapper objectMapper;
  private final CacheClient cacheClient;
  private final String serviceName;
  private final Set<String> ownedBizTypes;

  public JdbcProcessProfileRepository(
      @Value("${alpha.kernel.profiles-location:classpath*:process-profiles/*.yml}") String locationPattern,
      ObjectProvider<CacheClient> cacheClientProvider,
      JdbcClient jdbc,
      ObjectMapper objectMapper,
      @Value("${spring.application.name:demo-app}") String serviceName,
      @Value("${alpha.kernel.profile.owned-biz-types:}") String ownedBizTypesRaw) {
    super(locationPattern, cacheClientProvider);
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
    this.cacheClient = cacheClientProvider.getIfAvailable();
    this.serviceName = serviceName;
    this.ownedBizTypes = (ownedBizTypesRaw == null || ownedBizTypesRaw.isBlank())
        ? Set.of()
        : Arrays.stream(ownedBizTypesRaw.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toSet());
  }

  @PostConstruct
  @Override
  public void loadAll() throws Exception {
    super.loadAll();
    for (ProcessProfile p : yamlProfiles()) {
      if (!isOwnedBizType(p.bizType())) {
        continue;
      }
      try {
        jdbc.sql("""
            INSERT IGNORE INTO t_annuity_process_profile
              (profile_key, biz_type, owner_service, description, profile_json, enabled)
            VALUES (:k, :bt, :svc, :d, :json, TRUE)
            """)
            .param("k", p.profileKey())
            .param("bt", p.bizType())
            .param("svc", serviceName)
            .param("d", p.bizType() + " 流程策略")
            .param("json", toJson(p))
            .update();
      } catch (Exception ex) {
        log.warn("同步 YAML 流程配置到数据库跳过: key={}, err={}", p.profileKey(), ex.getMessage());
      }
    }
    // 启动预热缓存
    if (cacheClient != null) {
      try {
        List<ProcessProfile> all = loadOwnedFromDb();
        cacheClient.put(CACHE_NAME, cacheKeyAll(), toJson(all));
        log.info("启动预热流程配置缓存完成: service={}, count={}", serviceName, all.size());
      } catch (Exception ex) {
        log.warn("启动预热流程配置缓存失败: {}", ex.getMessage());
      }
    }
  }

  @Override
  public ProcessProfile resolve(
      String bizType, String customerCode, String productCode,
      String planCode, KernelEnums.OperationMode mode, String accountManagerCode) {
    List<ProcessProfile> candidates = findAllOwned();
    return matchFromList(candidates, bizType, customerCode, productCode, planCode, mode, accountManagerCode)
        .orElseGet(() -> super.resolve(bizType, customerCode, productCode, planCode, mode, accountManagerCode));
  }

  /** 模拟 6 维匹配（用于配置预览接口，不走兜底写入） */
  public Optional<ProcessProfile> previewMatch(
      String bizType, String customerCode, String productCode,
      String planCode, KernelEnums.OperationMode mode, String accountManagerCode) {
    return matchFromList(findAllOwned(), bizType, customerCode, productCode, planCode, mode, accountManagerCode);
  }

  public List<ProcessProfile> findAllOwned() {
    if (cacheClient != null) {
      String json = cacheClient.getOrLoad(CACHE_NAME, cacheKeyAll(), String.class, () -> toJson(loadOwnedFromDb()));
      return fromJsonList(json);
    }
    return loadOwnedFromDb();
  }

  public Optional<ProcessProfile> findByKey(String profileKey) {
    return findAllOwned().stream().filter(p -> p.profileKey().equals(profileKey)).findFirst();
  }

  public ProcessProfile save(ProcessProfile profile) {
    if (!isOwnedBizType(profile.bizType())) {
      throw new IllegalArgumentException("当前服务(" + serviceName + ")无权管理业务类型: " + profile.bizType());
    }
    jdbc.sql("""
        INSERT INTO t_annuity_process_profile
          (profile_key, biz_type, owner_service, description, profile_json, enabled)
        VALUES (:k, :bt, :svc, :d, :json, TRUE)
        ON DUPLICATE KEY UPDATE
          biz_type = VALUES(biz_type),
          owner_service = VALUES(owner_service),
          profile_json = VALUES(profile_json),
          enabled = TRUE
        """)
        .param("k", profile.profileKey())
        .param("bt", profile.bizType())
        .param("svc", serviceName)
        .param("d", profile.bizType() + " 流程策略")
        .param("json", toJson(profile))
        .update();
    evictCache();
    return profile;
  }

  public void deleteByKey(String profileKey) {
    jdbc.sql("DELETE FROM t_annuity_process_profile WHERE profile_key = :k")
        .param("k", profileKey)
        .update();
    evictCache();
  }

  public int computeScore(ProcessProfile p) {
    int score = 0;
    if (isSpecific(p.customerCode())) score += 1;
    if (isSpecific(p.productCode())) score += 2;
    if (isSpecific(p.planCode())) score += 4;
    if (p.operationMode() != null) score += 2;
    if (isSpecific(p.accountManagerCode())) score += 2;
    return score;
  }

  public Set<String> ownedBizTypes() {
    return ownedBizTypes;
  }

  private List<ProcessProfile> loadOwnedFromDb() {
    List<ProcessProfile> rows = jdbc.sql("""
        SELECT profile_json FROM t_annuity_process_profile
        WHERE enabled = TRUE
        ORDER BY profile_key ASC
        """)
        .query((rs, n) -> fromJson(rs.getString("profile_json")))
        .list();
    return rows.stream().filter(p -> isOwnedBizType(p.bizType())).toList();
  }

  private Optional<ProcessProfile> matchFromList(
      List<ProcessProfile> list, String bizType, String customerCode, String productCode,
      String planCode, KernelEnums.OperationMode mode, String accountManagerCode) {
    return list.stream()
        .filter(p -> Objects.equals(p.bizType(), bizType))
        .filter(p -> matches(p.customerCode(), customerCode))
        .filter(p -> matches(p.productCode(), productCode))
        .filter(p -> matches(p.planCode(), planCode))
        .filter(p -> p.operationMode() == null || p.operationMode() == mode)
        .filter(p -> matches(p.accountManagerCode(), accountManagerCode))
        .max(Comparator.comparingInt(this::computeScore));
  }

  private boolean isOwnedBizType(String bizType) {
    return ownedBizTypes.isEmpty() || (bizType != null && ownedBizTypes.contains(bizType));
  }

  private void evictCache() {
    if (cacheClient != null) {
      cacheClient.evict(CACHE_NAME, cacheKeyAll());
      log.info("已广播失效流程配置缓存: service={}, cacheKey={}", serviceName, cacheKeyAll());
    }
  }

  private String cacheKeyAll() {
    return "ALL:" + serviceName;
  }

  private static boolean matches(String ruleVal, String actual) {
    return ruleVal == null || ruleVal.isBlank() || "*".equals(ruleVal) || ruleVal.equals(actual);
  }

  private static boolean isSpecific(String v) {
    return v != null && !v.isBlank() && !"*".equals(v);
  }

  private String toJson(Object obj) {
    try { return objectMapper.writeValueAsString(obj); }
    catch (Exception e) { throw new IllegalStateException(e); }
  }

  private ProcessProfile fromJson(String json) {
    try { return objectMapper.readValue(json, ProcessProfile.class); }
    catch (Exception e) { throw new IllegalStateException(e); }
  }

  private List<ProcessProfile> fromJsonList(String json) {
    try { return objectMapper.readValue(json, new TypeReference<>() {}); }
    catch (Exception e) { throw new IllegalStateException(e); }
  }
}
