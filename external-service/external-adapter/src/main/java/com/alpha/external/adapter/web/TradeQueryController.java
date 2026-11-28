package com.alpha.external.adapter.web;

import com.alpha.core.page.PageResult;
import com.alpha.core.web.api.ApiResult;
import com.alpha.external.adapter.web.assembler.TradeWebAssembler;
import com.alpha.external.api.TradeQueryApi;
import com.alpha.external.api.dto.PortfolioItemDTO;
import com.alpha.external.api.dto.PortfolioQueryDTO;
import com.alpha.external.application.service.PortfolioAssetQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class TradeQueryController implements TradeQueryApi {

  private final PortfolioAssetQueryService queryService;
  private final TradeWebAssembler assembler;

  @Override
  public ApiResult<PageResult<PortfolioItemDTO>> queryPortfolioBalance(PortfolioQueryDTO query) {
    PageResult<PortfolioItemDTO> pageResult = queryService
        .queryPortfolioBalance(assembler.toQuery(query))
        .map(assembler::toItemDTO);

    return ApiResult.success(pageResult);
  }

}
