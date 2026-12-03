package com.alpha.auth.infrastructure;

import com.alpha.auth.domain.model.AuthModels;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * 认证领域事件发布适配器（单一职责，与外部认证核验解耦）。
 */
@Component
public class SpringAuthEventPublisher implements AuthModels.AuthEventPublisherPort {

  private final ApplicationEventPublisher springEvents;

  public SpringAuthEventPublisher(ApplicationEventPublisher springEvents) {
    this.springEvents = springEvents;
  }

  @Override
  public void publish(Object event) {
    if (springEvents != null && event != null) {
      springEvents.publishEvent(event);
    }
  }
}
