package com.alpha.external.integration.trade.registry.invalid.mismatch;

import com.alpha.external.integration.trade.api.TradeEndpoint;
import com.alpha.external.integration.trade.api.TradeRequest;

@TradeEndpoint(code = "8002", type = TradeEndpoint.Type.REQUEST)
public record MismatchReq() implements TradeRequest<String> {
}
