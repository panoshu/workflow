package com.alpha.external.integration.trade.registry.invalid.missingres;

import com.alpha.external.integration.trade.api.TradeEndpoint;
import com.alpha.external.integration.trade.api.TradeRequest;

@TradeEndpoint(code = "8001", type = TradeEndpoint.Type.REQUEST)
public record OrphanReq() implements TradeRequest<String> {
}
