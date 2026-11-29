package com.alpha.demo.handler;

import com.alpha.core.event.api.DomainEventHandler;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.demo.domain.ApplyCreatedEvent;
import com.alpha.demo.domain.BalanceQueriedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Slf4j
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
public class PortfolioApplyEventHandler {

  private final BusinessIdContext businessIdContext;

  /**
   * 记录消费轨迹，供演示与端到端测试断言顺序
   */
  private final List<String> consumedAuditTrail = new CopyOnWriteArrayList<>();

  @Bean
  public DomainEventHandler<ApplyCreatedEvent> applyCreatedEventHandler() {
    return new DomainEventHandler<>() {
      @Override
      public Class<ApplyCreatedEvent> supportedEventType() {
        return ApplyCreatedEvent.class;
      }

      @Override
      public void handle(ApplyCreatedEvent event) {
        String currentBiz = businessIdContext.current().orElse("-");
        log.info(
            "【事件消费-1】申请单已创建: aggregateId={}, parentBatchId={}, 当前上下文={}",
            event.aggregateId(),
            event.parentBatchId(),
            currentBiz);
        consumedAuditTrail.add("1:ApplyCreated:" + event.aggregateId() + ":" + currentBiz);
      }
    };
  }

  @Bean
  public DomainEventHandler<BalanceQueriedEvent> balanceQueriedEventHandler() {
    return new DomainEventHandler<>() {
      @Override
      public Class<BalanceQueriedEvent> supportedEventType() {
        return BalanceQueriedEvent.class;
      }

      @Override
      public void handle(BalanceQueriedEvent event) {
        String currentBiz = businessIdContext.current().orElse("-");
        log.info(
            "【事件消费-2】组合余额核验完成: aggregateId={}, 可用总市值={}, 当前上下文={}",
            event.aggregateId(),
            event.totalAvailableMarketValue(),
            currentBiz);
        consumedAuditTrail.add("2:BalanceQueried:" + event.aggregateId() + ":" + currentBiz);
      }
    };
  }

  public List<String> getConsumedAuditTrail() {
    return List.copyOf(consumedAuditTrail);
  }

  public void clearAuditTrail() {
    consumedAuditTrail.clear();
  }
}
