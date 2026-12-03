package com.alpha.file.infrastructure.parser;

import com.alpha.core.cache.api.CacheClient;
import com.alpha.core.exception.SystemException;
import com.alpha.file.domain.exception.FileError;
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

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 数据库优先的表单解析与校验配置仓储（接入 JetCache BOTH 多级缓存）：
 * 1. 启动时将 YAML 种子幂等写入 file_form_parse_profile，并预热 form-parse-profile 缓存；
 * 2. 运行时优先命中 Caffeine L1 / Redis L2 缓存；
 * 3. 更新或删除时先写库再调用 CacheClient.evict 广播失效全集群 L1+L2 缓存。
 */
@Primary
@Repository
public class JdbcFormParseProfileRepository extends YamlFormParseProfileRepository {

  private static final Logger log = LoggerFactory.getLogger(JdbcFormParseProfileRepository.class);
  private static final String CACHE_NAME = "form-parse-profile";
  private static final String CACHE_KEY_ALL = "ALL";

  private final JdbcClient jdbc;
  private final ObjectMapper objectMapper;
  private final CacheClient cacheClient;

  public JdbcFormParseProfileRepository(
      @Value("${file.parse.profiles-location:classpath*:form-profiles/*.yml}") String locationPattern,
      JdbcClient jdbc,
      ObjectMapper objectMapper,
      ObjectProvider<CacheClient> cacheProvider) {
    super(locationPattern);
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
    this.cacheClient = cacheProvider.getIfAvailable();
  }

  @PostConstruct
  @Override
  public void loadAll() throws Exception {
    super.loadAll();
    for (FormParseProfile p : yamlProfiles()) {
      try {
        jdbc.sql("""
                INSERT IGNORE INTO file_form_parse_profile (profile_key, biz_type, description, profile_json, enabled)
                VALUES (:k, :bt, :d, :json, TRUE)
                """)
            .param("k", p.profileKey())
            .param("bt", p.bizType())
            .param("d", p.description())
            .param("json", toJson(p))
            .update();
      } catch (Exception ex) {
        log.warn("同步 YAML 表单配置到数据库跳过: key={}, err={}", p.profileKey(), ex.getMessage());
      }
    }
    if (cacheClient != null) {
      try {
        List<FormParseProfile> all = loadAllFromDb();
        cacheClient.put(CACHE_NAME, CACHE_KEY_ALL, toJsonList(all));
        log.info("启动预热表单解析配置缓存完成: count={}", all.size());
      } catch (Exception ex) {
        log.warn("启动预热表单解析配置缓存失败: {}", ex.getMessage());
      }
    }
  }

  @Override
  public Optional<FormParseProfile> resolve(String bizType, Map<String, String> bizContext) {
    if (bizContext != null && bizContext.containsKey("customerCode")) {
      String exactKey = bizType + ":" + bizContext.get("customerCode");
      Optional<FormParseProfile> exact = findByKey(exactKey);
      if (exact.isPresent()) {
        return exact;
      }
    }
    Optional<FormParseProfile> dbDefault = findByKey(bizType + ":DEFAULT");
    return dbDefault.isPresent() ? dbDefault : super.resolve(bizType, bizContext);
  }

  public List<FormParseProfile> findAll() {
    if (cacheClient != null) {
      String json = cacheClient.getOrLoad(CACHE_NAME, CACHE_KEY_ALL, String.class, () -> toJsonList(loadAllFromDb()));
      return fromJsonList(json);
    }
    return loadAllFromDb();
  }

  public Optional<FormParseProfile> findByKey(String profileKey) {
    return findAll().stream().filter(p -> p.profileKey().equals(profileKey)).findFirst();
  }

  public FormParseProfile save(FormParseProfile profile) {
    jdbc.sql("""
            INSERT INTO file_form_parse_profile (profile_key, biz_type, description, profile_json, enabled)
            VALUES (:k, :bt, :d, :json, TRUE)
            ON DUPLICATE KEY UPDATE
              biz_type = VALUES(biz_type),
              description = VALUES(description),
              profile_json = VALUES(profile_json),
              enabled = TRUE
            """)
        .param("k", profile.profileKey())
        .param("bt", profile.bizType())
        .param("d", profile.description())
        .param("json", toJson(profile))
        .update();
    evictCache();
    return profile;
  }

  public void deleteByKey(String profileKey) {
    jdbc.sql("DELETE FROM file_form_parse_profile WHERE profile_key = :k")
        .param("k", profileKey)
        .update();
    evictCache();
  }

  private List<FormParseProfile> loadAllFromDb() {
    return jdbc.sql("""
            SELECT profile_json FROM file_form_parse_profile
            WHERE enabled = TRUE
            ORDER BY profile_key ASC
            """)
        .query((rs, n) -> fromJson(rs.getString("profile_json")))
        .list();
  }

  private void evictCache() {
    if (cacheClient != null) {
      cacheClient.evict(CACHE_NAME, CACHE_KEY_ALL);
      log.info("已广播失效表单解析配置缓存: cacheKey={}", CACHE_KEY_ALL);
    }
  }

  private String toJson(FormParseProfile profile) {
    try {
      return objectMapper.writeValueAsString(profile);
    } catch (Exception ex) {
      throw new SystemException(FileError.SERIALIZATION_FAILED, ex);
    }
  }

  private String toJsonList(List<FormParseProfile> list) {
    try {
      return objectMapper.writeValueAsString(list);
    } catch (Exception ex) {
      throw new SystemException(FileError.SERIALIZATION_FAILED, ex);
    }
  }

  private FormParseProfile fromJson(String json) {
    try {
      return objectMapper.readValue(json, FormParseProfile.class);
    } catch (Exception ex) {
      throw new SystemException(FileError.SERIALIZATION_FAILED, ex);
    }
  }

  private List<FormParseProfile> fromJsonList(String json) {
    try {
      return objectMapper.readValue(json, new TypeReference<>() {
      });
    } catch (Exception ex) {
      throw new SystemException(FileError.SERIALIZATION_FAILED, ex);
    }
  }
}
