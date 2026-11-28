package com.alpha.external.integration.trade.adapter.mapper;

import com.alpha.core.page.PageQuery;
import com.alpha.core.page.PageResult;
import com.alpha.external.application.dto.PortfolioAssetItem;
import com.alpha.external.application.dto.PortfolioAssetQuery;
import com.alpha.external.integration.trade.dto.Query5564Req;
import com.alpha.external.integration.trade.dto.Query5564Resp;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

import java.util.List;

@Mapper(componentModel = "spring")
public interface Trade5564Mapper {

  @Mapping(target = "annuityPlanNo", source = "annuityProductNo")
  @Mapping(target = "beginRecordPos", expression = "java(Math.toIntExact(query.pageQuery().offset()) + 1)")
  @Mapping(target = "recordCount", expression = "java(query.pageQuery().size())")
  Query5564Req to5564Req(PortfolioAssetQuery query);

  @Mapping(target = "lockStatus.subscriptionLocked", source = "subscriptionLockFlag", qualifiedByName = "isLocked")
  @Mapping(target = "lockStatus.redemptionLocked", source = "redemptionLockFlag", qualifiedByName = "isLocked")
  @Mapping(target = "shares.current", source = "currentShares")
  @Mapping(target = "shares.available", source = "availableShares")
  @Mapping(target = "shares.frozen", source = "frozenShares")
  @Mapping(target = "netValue.unitValue", source = "netUnitValue")
  @Mapping(target = "netValue.navDate", source = "valuationDate")
  @Mapping(target = "marketValue.total", source = "currentMarketValue")
  @Mapping(target = "marketValue.available", source = "availableMarketValue")
  @Mapping(target = "marketValue.frozen", source = "frozenMarketValue")
  @Mapping(target = "canSubscribe", source = "subscriptionLockFlag", qualifiedByName = "isUnlocked")
  @Mapping(target = "canRedeem", source = "redemptionLockFlag", qualifiedByName = "isUnlocked")
  PortfolioAssetItem toAssetItem(Query5564Resp.PortfolioItem item);

  List<PortfolioAssetItem> toAssetItems(List<Query5564Resp.PortfolioItem> items);

  default PageResult<PortfolioAssetItem> toPageResult(Query5564Resp res, PageQuery pageQuery) {
    if (res == null) {
      return PageResult.empty(pageQuery);
    }
    List<PortfolioAssetItem> items = toAssetItems(res.items());
    long total = res.totalCount() != null ? res.totalCount() : items.size();
    return PageResult.of(items, total, pageQuery);
  }

  @Named("isLocked")
  default boolean isLocked(String flag) {
    return "1".equals(flag) || "Y".equalsIgnoreCase(flag) || "true".equalsIgnoreCase(flag);
  }

  @Named("isUnlocked")
  default boolean isUnlocked(String flag) {
    return !isLocked(flag);
  }
}
