package com.alpha.external.api.dto;

import java.math.BigDecimal;

/**
 * 5564 投资组合查询响应（分页复用）
 */
public record PortfolioItemDTO(
    String accountNo,
    String accountName,
    String portfolioNo,
    String portfolioName,
    String valuationDate,
    LockStatusDTO lockStatus,
    SharesInfoDTO shares,
    NetValueInfoDTO netValue,
    MarketValueInfoDTO marketValue,
    boolean canSubscribe,
    boolean canRedeem
) {
  public record LockStatusDTO(boolean subscriptionLocked, boolean redemptionLocked) {
  }

  public record SharesInfoDTO(BigDecimal current, BigDecimal available, BigDecimal frozen) {
  }

  public record NetValueInfoDTO(BigDecimal unitValue, String navDate) {
  }

  public record MarketValueInfoDTO(BigDecimal total, BigDecimal available, BigDecimal frozen) {
  }
}
