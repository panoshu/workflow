package com.alpha.external.integration.trade.adapter.mapper;

import com.alpha.core.page.PageQuery;
import com.alpha.core.page.PageResult;
import com.alpha.external.application.dto.PortfolioAssetItem;
import com.alpha.external.application.dto.PortfolioAssetQuery;
import com.alpha.external.integration.trade.dto.Query5564Req;
import com.alpha.external.integration.trade.dto.Query5564Resp;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Trade5564MapperTest
 *
 * @author <a href="mailto: admin@panoshu.top">panoshu</a>
 * @since 2026/11/28 11:20
 */
class Trade5564MapperTest {

  private final Trade5564Mapper mapper = Mappers.getMapper(Trade5564Mapper.class);

  @Test
  @DisplayName("应用查询条件转换为 5564 请求报文（验证 1-based 偏移换算与字段重命名）")
  void shouldConvertQueryTo5564Req() {
    // 第 3 页，每页 15 条 -> offset = 30 -> BeginRecordPos = 31, RecordCount = 15
    PortfolioAssetQuery query = new PortfolioAssetQuery(
        "7", "T001", "张三",
        "CUST100001", "PLAN200001", "NJ0001", "01",
        PageQuery.of(3, 15)
    );

    Query5564Req req = mapper.to5564Req(query);

    assertEquals("CUST100001", req.enterpriseCustomerNo());
    assertEquals("PLAN200001", req.enterprisePlanNo());
    assertEquals("NJ0001", req.annuityPlanNo()); // annuityProductNo -> annuityPlanNo
    assertEquals("01", req.accountNo());
    assertEquals(31, req.beginRecordPos());
    assertEquals(15, req.recordCount());
  }

  @Test
  @DisplayName("5564 响应报文转换为 PageResult（验证扁平转嵌套、封闭期标志与可申赎状态联动）")
  void shouldConvert5564ResToPageResult() {
    Query5564Resp.PortfolioItem rawItem = new Query5564Resp.PortfolioItem(
        "20261127",
        "01",
        "企业缴费账户",
        "ZH001",
        "稳健增利组合",
        "4",
        "0", // SGFBQBZ = 0 -> 未锁定 -> canSubscribe = true
        "1", // SHFBQBZ = 1 -> 已锁定 -> canRedeem = false
        new BigDecimal("100000.00"),
        new BigDecimal("80000.00"),
        new BigDecimal("20000.00"),
        new BigDecimal("1.2564"),
        new BigDecimal("125640.00"),
        new BigDecimal("100512.00"),
        new BigDecimal("25128.00")
    );

    Query5564Resp res = new Query5564Resp(
        42, 11, 10, "1",
        "CUST100001", "PLAN200001",
        new Query5564Resp.Result(List.of(rawItem))
    );
    PageQuery pageQuery = PageQuery.of(2, 10);

    PageResult<PortfolioAssetItem> result = mapper.toPageResult(res, pageQuery);

    assertEquals(42L, result.total());
    assertEquals(2, result.page());
    assertEquals(10, result.size());
    assertEquals(1, result.records().size());

    PortfolioAssetItem item = result.records().getFirst();
    assertEquals("01", item.accountNo());
    assertEquals("ZH001", item.portfolioNo());
    assertFalse(item.lockStatus().subscriptionLocked());
    assertTrue(item.lockStatus().redemptionLocked());
    assertTrue(item.canSubscribe());
    assertFalse(item.canRedeem());
    assertEquals(new BigDecimal("1.2564"), item.netValue().unitValue());
    assertEquals("20261127", item.netValue().navDate());
    assertEquals(new BigDecimal("125640.00"), item.marketValue().total());
  }

  @Test
  @DisplayName("当 5564 响应为 null 或明细为空时返回安全空分页结果")
  void shouldReturnEmptyPageResultWhenResponseIsNullOrEmpty() {
    PageQuery pageQuery = PageQuery.of(1, 20);

    PageResult<PortfolioAssetItem> nullResult = mapper.toPageResult(null, pageQuery);
    assertTrue(nullResult.records().isEmpty());
    assertEquals(0L, nullResult.total());
    assertEquals(1, nullResult.page());

    Query5564Resp emptyRes = new Query5564Resp(0, 1, 20, "0", "CUST1", "PLAN1", null);
    PageResult<PortfolioAssetItem> emptyItemsResult = mapper.toPageResult(emptyRes, pageQuery);
    assertTrue(emptyItemsResult.records().isEmpty());
    assertEquals(0L, emptyItemsResult.total());
  }
}
