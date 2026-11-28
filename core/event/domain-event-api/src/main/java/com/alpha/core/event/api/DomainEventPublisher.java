package com.alpha.core.event.api;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.domain.event.DomainEventSource;

import java.util.List;
import java.util.Objects;

/**
 * 领域事件发布门面（供 ApplicationService 调用）。
 *
 * <p>必须在业务数据库事务内调用：框架会将事件按顺序原子写入本地发件箱，
 * 事务提交后自动按同一 BusinessId 严格串行投递。
 */
public interface DomainEventPublisher {

  /**
   * 按列表顺序将领域事件写入当前事务的发件箱。
   */
  void publishAll(List<? extends DomainEvent> events);

  /**
   * 便捷方法：直接从聚合根（{@link DomainEventSource}）按产生顺序提取未发布事件并清空聚合根内部事件队列。
   */
  default void publishFrom(DomainEventSource source) {
    Objects.requireNonNull(source, "source must not be null");
    if (!source.hasDomainEvents()) {
      return;
    }
    List<DomainEvent> events = source.domainEvents();
    try {
      publishAll(events);
    } finally {
      source.clearDomainEvents();
    }
  }
}
