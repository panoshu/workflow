package com.alpha.core.event.starter.transport;

import com.alpha.core.domain.event.DomainEvent;
import com.alpha.core.event.starter.outbox.OutboxEventRecord;

/**
 * 领域事件投递通道扩展点（支持进程内顺序分发、RocketMQ 顺序消息发送或组合通道）。
 */
public interface EventTransport {

  /**
   * 投递单条事件（调用前框架已恢复原 BusinessIdContext）。
   * 若投递或同步消费失败抛出异常，Relay 将触发“同 businessId 队头阻塞”保护并按序重试。
   */
  void send(OutboxEventRecord rawRecord, DomainEvent deserializedEvent) throws Exception;
}
