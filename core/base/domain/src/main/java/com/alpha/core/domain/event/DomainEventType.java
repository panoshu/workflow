package com.alpha.core.domain.event;

import java.lang.annotation.*;

/**
 * 声明领域事件的逻辑类型标识，避免类重命名或包迁移导致历史未投递事件反序列化失败。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface DomainEventType {
  String value();
}
