package com.alpha.core.domain.event;

import java.util.List;

/**
 * 领域事件来源。
 * 为事件收集组件提供统一的事件访问契约。
 */
public interface DomainEventSource {

  /**
   * 获取待处理领域事件。
   */
  List<DomainEvent> domainEvents();

  /**
   * 清除已处理的领域事件。
   */
  void clearDomainEvents();

  /**
   * 判断当前聚合是否产生了领域事件。
   */
  boolean hasDomainEvents();

}
