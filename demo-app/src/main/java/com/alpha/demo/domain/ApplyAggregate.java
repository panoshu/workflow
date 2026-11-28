package com.alpha.demo.domain;

import com.alpha.core.domain.entity.AggregateRoot;
import com.alpha.external.api.dto.PortfolioItemDTO;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public class ApplyAggregate extends AggregateRoot<ApplyId> {

  private final BatchId parentBatchId;
  private final String portfolioCode;
  private boolean balanceVerified;

  private ApplyAggregate(ApplyId id, BatchId parentBatchId, String portfolioCode) {
    super(id);
    this.parentBatchId = Objects.requireNonNull(parentBatchId, "parentBatchId must not be null");
    this.portfolioCode = Objects.requireNonNull(portfolioCode, "portfolioCode must not be null");
  }

  /**
   * 工厂方法创建申请单聚合根，并产生第 1 个领域事件：ApplyCreatedEvent
   */
  public static ApplyAggregate create(ApplyId id, BatchId parentBatchId, String portfolioCode) {
    ApplyAggregate aggregate = new ApplyAggregate(id, parentBatchId, portfolioCode);
    aggregate.registerEvent(
        new ApplyCreatedEvent(id.value(), parentBatchId.value(), portfolioCode, Instant.now()));
    return aggregate;
  }

  /**
   * 记录外部持仓余额核验结果，并产生第 2 个领域事件：BalanceQueriedEvent
   */
  public void recordBalanceVerification(List<PortfolioItemDTO> items) {
    if (this.balanceVerified) {
      throw new IllegalStateException("该申请单已完成余额核验，禁止重复操作");
    }
    this.balanceVerified = true;

    BigDecimal totalAvailable =
        items.stream()
            .map(item -> item.marketValue() != null && item.marketValue().available() != null
                ? item.marketValue().available()
                : BigDecimal.ZERO)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

    registerEvent(
        new BalanceQueriedEvent(
            id().value(), portfolioCode, items.size(), totalAvailable, Instant.now()));
  }

  public String parentBatchId() {
    return parentBatchId.value();
  }

  public String portfolioCode() {
    return portfolioCode;
  }
}
