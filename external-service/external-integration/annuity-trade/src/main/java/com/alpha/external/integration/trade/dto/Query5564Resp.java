package com.alpha.external.integration.trade.dto;

import com.alpha.external.integration.trade.api.TradeEndpoint;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

/**
 * 5564 投资组合查询响应报文体。
 */
@TradeEndpoint(code = "5564", type = TradeEndpoint.Type.RESPONSE)
public record Query5564Resp(
    @JsonProperty("TotalCount") Integer totalCount,

    @JsonProperty("BeginRecordPos") Integer beginRecordPos,

    @JsonProperty("RecordCount") Integer recordCount,

    @JsonProperty("HasMoreFlag") String hasMoreFlag,

    @JsonProperty("QYKHH") String enterpriseCustomerNo,

    @JsonProperty("QYJHBH") String enterprisePlanNo,

    @JsonProperty("Result") Result result
) {
  public List<PortfolioItem> items() {
    return result != null ? result.items() : List.of();
  }

  public boolean hasMore() {
    return "1".equals(hasMoreFlag);
  }

  public record Result(@JsonProperty("Item") List<PortfolioItem> items) {
  }

  /**
   * 持仓明细项。字段名保持外部系统原始拼音缩写，不向内部泄漏。
   */
  public record PortfolioItem(
      @JsonProperty("GZRQ") String valuationDate,

      @JsonProperty("ZHBH") String accountNo,

      @JsonProperty("ZHMC") String accountName,

      @JsonProperty("TZZHBH") String portfolioNo,

      @JsonProperty("TZZHMC") String portfolioName,

      @JsonProperty("TZZHJQWS") String portfolioPrecision,

      @JsonProperty("SGFBQBZ") String subscriptionLockFlag,

      @JsonProperty("SHFBQBZ") String redemptionLockFlag,

      @JsonProperty("DQSE") BigDecimal currentShares,

      @JsonProperty("DQKYSE") BigDecimal availableShares,

      @JsonProperty("DQDJSE") BigDecimal frozenShares,

      @JsonProperty("DWJZ") BigDecimal netUnitValue,

      @JsonProperty("DQSZ") BigDecimal currentMarketValue,

      @JsonProperty("DQKYSZ") BigDecimal availableMarketValue,

      @JsonProperty("DQDJSZ") BigDecimal frozenMarketValue
  ) {
  }
}
