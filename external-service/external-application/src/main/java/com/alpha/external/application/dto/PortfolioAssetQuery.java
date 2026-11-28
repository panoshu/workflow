package com.alpha.external.application.dto;

import com.alpha.core.page.PageQuery;

public record PortfolioAssetQuery(
    String channel,
    String tellerNo,
    String tellerName,
    String enterpriseCustomerNo,
    String enterprisePlanNo,
    String annuityProductNo,
    String accountNo,
    PageQuery pageQuery
) {
  public PortfolioAssetQuery {
    pageQuery = pageQuery != null ? pageQuery : PageQuery.defaults();
  }
}
