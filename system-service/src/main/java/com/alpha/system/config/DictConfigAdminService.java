package com.alpha.system.config;

import com.alpha.core.config.api.ConfigClient;
import com.alpha.core.config.api.DictItem;
import com.alpha.system.api.SystemDtos;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 字典与动态配置管理服务（写入后自动通过 core/config + JetCache 广播失效全集群缓存）。
 */
@Service
public class DictConfigAdminService {

  private final ConfigClient configClient;
  private final JdbcClient jdbc;

  public DictConfigAdminService(ConfigClient configClient, JdbcClient jdbc) {
    this.configClient = configClient;
    this.jdbc = jdbc;
  }

  public List<SystemDtos.ConfigItemView> listConfigs() {
    return jdbc.sql("SELECT config_key, config_value, description, updated_at FROM sys_config_item ORDER BY config_key ASC")
        .query((rs, n) -> new SystemDtos.ConfigItemView(
            rs.getString("config_key"),
            rs.getString("config_value"),
            rs.getString("description"),
            rs.getTimestamp("updated_at").toInstant()))
        .list();
  }

  public String getConfig(String key) {
    return configClient.getString(key, "");
  }

  public void saveConfig(SystemDtos.ConfigItemReq req) {
    configClient.putConfig(req.key(), req.value(), req.description());
  }

  public List<DictItem> getDict(String dictType) {
    return configClient.getDictItems(dictType);
  }

  public void saveDict(SystemDtos.DictItemReq req) {
    configClient.putDictItem(req.dictType(), req.itemCode(), req.itemLabel(), req.sortOrder(), req.enabled());
  }
}
