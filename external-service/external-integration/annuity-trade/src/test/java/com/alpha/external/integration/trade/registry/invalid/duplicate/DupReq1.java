// DupReq1.java
package com.alpha.external.integration.trade.registry.invalid.duplicate;

import com.alpha.external.integration.trade.api.TradeEndpoint;
import com.alpha.external.integration.trade.api.TradeRequest;

@TradeEndpoint(code = "8003", type = TradeEndpoint.Type.REQUEST)
public record DupReq1() implements TradeRequest<String> {
}
