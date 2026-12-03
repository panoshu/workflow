package com.alpha.core.config.starter;

import com.alpha.core.cache.api.CacheClient;
import com.alpha.core.config.api.ConfigClient;
import com.alpha.core.config.api.DictItem;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;
import java.util.Optional;

/**
 * 基于 MySQL/JDBC + 多级缓存（JetCache BOTH + syncLocal 广播失效）的动态配置与字典实现。
 */
public class JdbcCachedConfigClient implements ConfigClient {

  public static final String CACHE_CONFIG = "sys-config";
  public static final String CACHE_DICT = "sys-dict";
  private static final String NULL_SENTINEL = "__NULL__";

  private final JdbcClient jdbc;
  private final CacheClient cacheClient;
  private final ObjectMapper objectMapper;

  public JdbcCachedConfigClient(JdbcClient jdbc, CacheClient cacheClient, ObjectMapper objectMapper) {
    this.jdbc = jdbc;
    this.cacheClient = cacheClient;
    this.objectMapper = objectMapper;
  }

  @Override
  public Optional<String> getString(String configKey) {
    if (cacheClient == null) {
      return loadConfigFromDb(configKey);
    }
    String val = cacheClient.getOrLoad(CACHE_CONFIG, configKey, String.class,
        () -> loadConfigFromDb(configKey).orElse(NULL_SENTINEL));
    return NULL_SENTINEL.equals(val) ? Optional.empty() : Optional.ofNullable(val);
  }

  @Override
  public List<DictItem> getDictItems(String dictType) {
    if (cacheClient == null) {
      return loadDictFromDb(dictType);
    }
    String json = cacheClient.getOrLoad(CACHE_DICT, dictType, String.class, () -> {
      try {
        return objectMapper.writeValueAsString(loadDictFromDb(dictType));
      } catch (Exception ex) {
        throw new IllegalStateException(ex);
      }
    });
    try {
      return objectMapper.readValue(json, new TypeReference<>() {
      });
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  @Override
  public void putConfig(String configKey, String configValue, String description) {
    jdbc.sql("""
            INSERT INTO sys_config_item (config_key, config_value, description)
            VALUES (:k, :v, :d)
            ON DUPLICATE KEY UPDATE config_value = VALUES(config_value), description = VALUES(description)
            """)
        .param("k", configKey)
        .param("v", configValue)
        .param("d", description)
        .update();
    evictConfig(configKey);
  }

  @Override
  public void putDictItem(String dictType, String itemCode, String itemLabel, int sortOrder, boolean enabled) {
    jdbc.sql("""
            INSERT INTO sys_dict_item (dict_type, item_code, item_label, sort_order, enabled)
            VALUES (:t, :c, :l, :s, :e)
            ON DUPLICATE KEY UPDATE item_label = VALUES(item_label), sort_order = VALUES(sort_order), enabled = VALUES(enabled)
            """)
        .param("t", dictType)
        .param("c", itemCode)
        .param("l", itemLabel)
        .param("s", sortOrder)
        .param("e", enabled)
        .update();
    evictDict(dictType);
  }

  @Override
  public void evictConfig(String configKey) {
    if (cacheClient != null) {
      cacheClient.evict(CACHE_CONFIG, configKey);
    }
  }

  @Override
  public void evictDict(String dictType) {
    if (cacheClient != null) {
      cacheClient.evict(CACHE_DICT, dictType);
    }
  }

  private Optional<String> loadConfigFromDb(String configKey) {
    return jdbc.sql("SELECT config_value FROM sys_config_item WHERE config_key = :k")
        .param("k", configKey)
        .query(String.class)
        .optional();
  }

  private List<DictItem> loadDictFromDb(String dictType) {
    return jdbc.sql("""
            SELECT dict_type, item_code, item_label, sort_order, enabled
            FROM sys_dict_item
            WHERE dict_type = :t
            ORDER BY sort_order ASC
            """)
        .param("t", dictType)
        .query((rs, n) -> new DictItem(
            rs.getString("dict_type"),
            rs.getString("item_code"),
            rs.getString("item_label"),
            rs.getInt("sort_order"),
            rs.getBoolean("enabled")))
        .list();
  }
}
