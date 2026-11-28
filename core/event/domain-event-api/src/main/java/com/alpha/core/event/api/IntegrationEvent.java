package com.alpha.core.event.api;

import com.alpha.core.domain.event.DomainEvent;

/**
 * 跨微服务集成事件标记契约（纯接口，供需要外发到 MQ 的事件实现）。
 *
 * <p>未实现此接口的普通 {@link DomainEvent} 默认仅在进程内顺序消费，不会外发到消息中间件。
 */
public interface IntegrationEvent extends DomainEvent {

  /**
   * 目标消息主题（Topic），也可通过配置文件 {@code alpha.domain-event.rocketmq.topic-mappings} 覆盖。
   */
  String topic();

  /**
   * 消息过滤标签（Tag），默认 "*"。
   */
  default String tag() {
    return "*";
  }
}
