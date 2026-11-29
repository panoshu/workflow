package com.alpha.demo.domain;

import com.alpha.core.domain.event.DomainEvent;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 事件 2：外部交易系统组合可用市值核验完成
 */
public record BalanceQueriedEvent(
    String aggregateId,
    String portfolioCode,
    int itemCount,
    BigDecimal totalAvailableMarketValue,
    Instant occurredAt) implements DomainEvent {
}
