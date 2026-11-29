package com.alpha.core.event.api;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.types.Identifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("DomainEventPublisher 聚合根事件提取与顺序契约测试")
class DomainEventPublisherTest {

  @Test
  @DisplayName("publishFrom 应严格按聚合根登记先后顺序提取事件，并在发布后清空聚合根事件队列")
  void shouldPublishEventsInOrderAndClearAggregate() {
    DummyAggregate aggregate = new DummyAggregate(new DummyId("AGG-001"));
    aggregate.executeSteps();
    assertThat(aggregate.hasDomainEvents()).isTrue();

    List<DomainEvent> captured = new ArrayList<>();
    DomainEventPublisher publisher = captured::addAll;

    publisher.publishFrom(aggregate);

    assertThat(captured)
        .extracting(e -> ((StepEvent) e).step())
        .containsExactly(1, 2, 3);
    assertThat(aggregate.hasDomainEvents()).isFalse();
    assertThat(aggregate.domainEvents()).isEmpty();
  }

  @Test
  @DisplayName("聚合根无未发布事件时，publishFrom 应直接短路不触发 publishAll")
  void shouldNoOpWhenAggregateHasNoEvents() {
    DummyAggregate aggregate = new DummyAggregate(new DummyId("AGG-002"));
    AtomicBoolean called = new AtomicBoolean(false);
    DomainEventPublisher publisher = events -> called.set(true);

    publisher.publishFrom(aggregate);

    assertThat(called).isFalse();
  }

  @Test
  @DisplayName("publishAll 抛出异常时，聚合根内部事件队列也必须清理防止重复脏读")
  void shouldClearEventsEvenIfPublishThrows() {
    DummyAggregate aggregate = new DummyAggregate(new DummyId("AGG-003"));
    aggregate.executeSteps();

    DomainEventPublisher failingPublisher =
        events -> {
          throw new IllegalStateException("模拟落盘失败");
        };

    assertThatThrownBy(() -> failingPublisher.publishFrom(aggregate))
        .isInstanceOf(IllegalStateException.class);
    assertThat(aggregate.hasDomainEvents()).isFalse();
  }

  record DummyId(String value) implements Identifier<String> {
  }

  record StepEvent(String aggregateId, int step, Instant occurredAt) implements DomainEvent {
  }

  static class DummyAggregate extends AggregateRoot<DummyId> {
    DummyAggregate(DummyId id) {
      super(id);
    }

    void executeSteps() {
      registerEvent(new StepEvent("agg-123", 1, Instant.now()));
      registerEvents(List.of(new StepEvent("agg-123", 2, Instant.now()), new StepEvent("agg-123", 3, Instant.now())));
    }
  }
}
