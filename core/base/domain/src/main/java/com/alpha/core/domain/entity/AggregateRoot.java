package com.alpha.core.domain.entity;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.domain.event.DomainEventSource;
import com.alpha.core.types.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 聚合根基类。
 *
 * @param <ID> 聚合根身份标识类型
 */
public abstract class AggregateRoot<ID extends Identifier<?>>
    extends Entity<ID>
    implements DomainEventSource {

  private final List<DomainEvent> domainEvents = new ArrayList<>();

  protected AggregateRoot(ID id) {
    super(id);
  }

  /**
   * 注册领域事件。
   * 由聚合根内部的业务行为调用。
   */
  protected final void registerEvent(DomainEvent event) {
    domainEvents.add(
        Objects.requireNonNull(event, "event must not be null")
    );
  }

  /**
   * 注册多个领域事件。
   * 保持注册时的先后顺序。
   */
  protected final void registerEvents(
      Iterable<? extends DomainEvent> events) {

    Objects.requireNonNull(events, "events must not be null");

    for (DomainEvent event : events) {
      registerEvent(event);
    }
  }

  @Override
  public final List<DomainEvent> domainEvents() {
    return List.copyOf(domainEvents);
  }

  @Override
  public final void clearDomainEvents() {
    domainEvents.clear();
  }

  @Override
  public final boolean hasDomainEvents() {
    return !domainEvents.isEmpty();
  }
}
