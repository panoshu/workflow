package com.alpha.external.integration.trade.registry.invalid.notimpl;

import com.alpha.external.integration.trade.api.TradeEndpoint;

@TradeEndpoint(code = "8004", type = TradeEndpoint.Type.REQUEST)
public record NotImplReq() {
}
