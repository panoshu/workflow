package com.alpha.external.integration.trade.api;

import com.alpha.external.integration.trade.protocol.TradeRootResponse;

/**
 * 内部业务调用外部交易系统的统一入口。
 */
public interface TradeService {
  <R> TradeRootResponse<R> execute(TradeRequest<R> request);
}
