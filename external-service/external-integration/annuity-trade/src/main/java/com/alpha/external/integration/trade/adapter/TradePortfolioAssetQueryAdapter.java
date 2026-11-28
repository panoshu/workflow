package com.alpha.external.integration.trade.adapter;

import com.alpha.core.page.PageResult;
import com.alpha.external.application.dto.PortfolioAssetItem;
import com.alpha.external.application.dto.PortfolioAssetQuery;
import com.alpha.external.application.port.PortfolioAssetQueryPort;
import com.alpha.external.integration.trade.adapter.mapper.Trade5564Mapper;
import com.alpha.external.integration.trade.api.TradeService;
import com.alpha.external.integration.trade.dto.Query5564Resp;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TradePortfolioAssetQueryAdapter implements PortfolioAssetQueryPort {

  private final TradeService tradeService;
  private final Trade5564Mapper mapper;

  @Override
  public PageResult<PortfolioAssetItem> queryPortfolioBalance(PortfolioAssetQuery query) {
    Query5564Resp response = tradeService.execute(mapper.to5564Req(query)).requireData();
    return mapper.toPageResult(response, query.pageQuery());
  }
}
