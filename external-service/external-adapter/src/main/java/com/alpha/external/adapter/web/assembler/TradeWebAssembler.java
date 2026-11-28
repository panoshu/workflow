package com.alpha.external.adapter.web.assembler;

import com.alpha.external.api.dto.PortfolioItemDTO;
import com.alpha.external.api.dto.PortfolioQueryDTO;
import com.alpha.external.application.dto.PortfolioAssetItem;
import com.alpha.external.application.dto.PortfolioAssetQuery;
import org.mapstruct.Mapper;

/**
 * TradeWebAssembler
 *
 * @author <a href="mailto: admin@panoshu.top">panoshu</a>
 * @since 2026/11/28 10:52
 */
@Mapper(componentModel = "spring")
public interface TradeWebAssembler {

  PortfolioAssetQuery toQuery(PortfolioQueryDTO dto);

  PortfolioItemDTO toItemDTO(PortfolioAssetItem item);
}
