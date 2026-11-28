package com.alpha.external.integration.trade.client;

import com.alpha.external.integration.trade.protocol.TradeRootRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.lianjiatech.retrofit.spring.boot.core.RetrofitClient;
import retrofit2.http.Body;
import retrofit2.http.POST;

/**
 * 外部交易系统唯一的 HTTP 调用入口；不同交易通过 TradeEndpoint 区分。
 */
@RetrofitClient(baseUrl = "${external.trade.url:http://25.35.2.20:18007/trade/api/}")
public interface TradeApiClient {
  @POST("query")
  @SuppressWarnings("rawtypes")
  JsonNode execute(@Body TradeRootRequest request);
}
