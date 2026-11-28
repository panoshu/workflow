package com.alpha.external.application.service;

import com.alpha.core.page.PageResult;
import com.alpha.external.application.dto.PortfolioAssetItem;
import com.alpha.external.application.dto.PortfolioAssetQuery;
import com.alpha.external.application.port.PortfolioAssetQueryPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PortfolioAssetQueryService {

  private final PortfolioAssetQueryPort portfolioAssetQueryPort;

  public PageResult<PortfolioAssetItem> queryPortfolioBalance(PortfolioAssetQuery query) {
    return portfolioAssetQueryPort.queryPortfolioBalance(query);
  }
}
