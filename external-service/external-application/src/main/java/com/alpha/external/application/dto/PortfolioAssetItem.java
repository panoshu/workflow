package com.alpha.external.application.dto;

import java.math.BigDecimal;

public record PortfolioAssetItem(
    String accountNo,
    String accountName,
    String portfolioNo,
    String portfolioName,
    String valuationDate,
    LockStatus lockStatus,
    SharesInfo shares,
    NetValueInfo netValue,
    MarketValueInfo marketValue,
    boolean canSubscribe,
    boolean canRedeem
) {
  public record LockStatus(boolean subscriptionLocked, boolean redemptionLocked) {
  }

  public record SharesInfo(BigDecimal current, BigDecimal available, BigDecimal frozen) {
  }

  public record NetValueInfo(BigDecimal unitValue, String navDate) {
  }

  public record MarketValueInfo(BigDecimal total, BigDecimal available, BigDecimal frozen) {
  }
}
