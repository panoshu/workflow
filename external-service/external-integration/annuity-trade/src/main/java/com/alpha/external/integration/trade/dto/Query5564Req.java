package com.alpha.external.integration.trade.dto;

import com.alpha.external.integration.trade.api.TradeEndpoint;
import com.alpha.external.integration.trade.api.TradeRequest;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.Serializable;

/**
 * 5564 企业年金计划投资组合查询请求报文。
 */
@TradeEndpoint(code = "5564", type = TradeEndpoint.Type.REQUEST)
public record Query5564Req(
    @JsonProperty("QYKHH") String enterpriseCustomerNo,

    @JsonProperty("QYJHBH") String enterprisePlanNo,

    @JsonProperty("NJJHBH") String annuityPlanNo,

    @JsonProperty("ZHBH") String accountNo,

    @JsonProperty("BeginRecordPos") Integer beginRecordPos,

    @JsonProperty("RecordCount") Integer recordCount
) implements Serializable, TradeRequest<Query5564Resp> {
}
