package com.alpha.external.api;

import com.alpha.core.page.PageResult;
import com.alpha.core.web.api.ApiResult;
import com.alpha.external.api.dto.PortfolioItemDTO;
import com.alpha.external.api.dto.PortfolioQueryDTO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/**
 * description
 *
 * @author <a href="mailto: hup@cj-pension.com.cn">hupan</a>
 * @version 1.0
 * @since 2026/2/5 15:20
 */
@HttpExchange("/api/v1/trade/portfolio")
public interface TradeQueryApi {

  /**
   * 查询投资组合持仓余额
   */
  @PostExchange("/balance")
  ApiResult<PageResult<PortfolioItemDTO>> queryPortfolioBalance(
      @RequestBody @Valid PortfolioQueryDTO query
  );
}
