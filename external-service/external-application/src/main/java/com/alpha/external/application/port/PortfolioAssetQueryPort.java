package com.alpha.external.application.port;

import com.alpha.core.page.PageResult;
import com.alpha.external.application.dto.PortfolioAssetItem;
import com.alpha.external.application.dto.PortfolioAssetQuery;

public interface PortfolioAssetQueryPort {

  PageResult<PortfolioAssetItem> queryPortfolioBalance(PortfolioAssetQuery query);
}
