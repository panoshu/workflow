package com.alpha.external.integration.trade.registry.invalid.mismatch;

import com.alpha.external.integration.trade.api.TradeEndpoint;

@TradeEndpoint(code = "8002", type = TradeEndpoint.Type.RESPONSE)
public record MismatchResp() {
}
