package com.alpha.core.event.api;

import com.alpha.core.domain.event.DomainEvent;

/**
 * 进程内领域事件顺序消费契约。
 *
 * <p>框架保证：
 * <ul>
 *   <li>同一 businessId 下的事件严格按产生先后顺序逐条调用 {@link #handle}。</li>
 *   <li>进入 {@link #handle} 前，框架已自动恢复事件产生时的 {@code BusinessIdContext}。</li>
 *   <li>内置基于 {@code eventId + consumerName} 的消费幂等去重保护。</li>
 * </ul>
 */
public interface DomainEventHandler<E extends DomainEvent> {

  /**
   * 消费者唯一标识（默认取实现类全限定名，用于消费幂等去重表）
   */
  default String consumerName() {
    return this.getClass().getName();
  }

  /**
   * 支持处理的领域事件类型
   */
  Class<E> supportedEventType();

  /**
   * 执行消费业务逻辑（抛出异常将阻断当前 businessId 后续事件并触发按序重试）
   */
  void handle(E event);
}
