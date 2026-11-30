package com.alpha.core.config.api;

import java.util.List;
import java.util.Optional;

/**
 * 统一动态配置与字典码表门面（屏蔽数据库与多级缓存实现细节）。
 */
public interface ConfigClient {

  Optional<String> getString(String configKey);

  default String getString(String configKey, String defaultValue) {
    return getString(configKey).orElse(defaultValue);
  }

  default boolean isFeatureEnabled(String featureKey, boolean defaultValue) {
    return getString(featureKey).map(Boolean::parseBoolean).orElse(defaultValue);
  }

  List<DictItem> getDictItems(String dictType);

  default Optional<String> getDictLabel(String dictType, String itemCode) {
    return getDictItems(dictType).stream()
        .filter(i -> i.enabled() && i.itemCode().equals(itemCode))
        .map(DictItem::itemLabel)
        .findFirst();
  }

  void putConfig(String configKey, String configValue, String description);

  void putDictItem(String dictType, String itemCode, String itemLabel, int sortOrder, boolean enabled);

  void evictConfig(String configKey);

  void evictDict(String dictType);
}
