package com.alpha.external.adapter.web.assembler;

import com.alpha.core.page.PageQuery;
import com.alpha.external.api.dto.PortfolioItemDTO;
import com.alpha.external.api.dto.PortfolioQueryDTO;
import com.alpha.external.application.dto.PortfolioAssetItem;
import com.alpha.external.application.dto.PortfolioAssetQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class TradeWebAssemblerTest {

  private final TradeWebAssembler assembler = Mappers.getMapper(TradeWebAssembler.class);

  @Test
  @DisplayName("PortfolioQueryDTO 转换为 PortfolioAssetQuery")
  void shouldConvertQueryDtoToAppQuery() {
    PortfolioQueryDTO dto = new PortfolioQueryDTO(
        "7", "T001", "张三",
        "CUST100001", "PLAN200001", "NJ0001", "01",
        PageQuery.of(2, 15)
    );

    PortfolioAssetQuery query = assembler.toQuery(dto);

    assertEquals("7", query.channel());
    assertEquals("T001", query.tellerNo());
    assertEquals("张三", query.tellerName());
    assertEquals("CUST100001", query.enterpriseCustomerNo());
    assertEquals("PLAN200001", query.enterprisePlanNo());
    assertEquals("NJ0001", query.annuityProductNo());
    assertEquals("01", query.accountNo());
    assertEquals(PageQuery.of(2, 15), query.pageQuery());
  }

  @Test
  @DisplayName("当 DTO 的 pageQuery 为 null 时，Application 查询对象自动填充默认分页")
  void shouldFallbackToDefaultPageQueryWhenNull() {
    PortfolioQueryDTO dto = new PortfolioQueryDTO(
        "7", "T001", "张三",
        "CUST100001", "PLAN200001", "NJ0001", null,
        null
    );

    PortfolioAssetQuery query = assembler.toQuery(dto);

    assertEquals(PageQuery.defaults(), query.pageQuery());
  }

  @Test
  @DisplayName("PortfolioAssetItem 递归嵌套映射为 PortfolioItemDTO")
  void shouldConvertNestedAssetItemToDto() {
    PortfolioAssetItem appItem = new PortfolioAssetItem(
        "01", "企业缴费账户", "ZH001", "稳健增利组合", "20261127",
        new PortfolioAssetItem.LockStatus(false, true),
        new PortfolioAssetItem.SharesInfo(new BigDecimal("1000.00"), new BigDecimal("800.00"), new BigDecimal("200.00")),
        new PortfolioAssetItem.NetValueInfo(new BigDecimal("1.2500"), "20261127"),
        new PortfolioAssetItem.MarketValueInfo(new BigDecimal("1250.00"), new BigDecimal("1000.00"), new BigDecimal("250.00")),
        true,
        false
    );

    PortfolioItemDTO dto = assembler.toItemDTO(appItem);

    assertEquals("01", dto.accountNo());
    assertEquals("ZH001", dto.portfolioNo());
    assertFalse(dto.lockStatus().subscriptionLocked());
    assertTrue(dto.lockStatus().redemptionLocked());
    assertEquals(new BigDecimal("800.00"), dto.shares().available());
    assertEquals(new BigDecimal("1.2500"), dto.netValue().unitValue());
    assertEquals("20261127", dto.netValue().navDate());
    assertEquals(new BigDecimal("1250.00"), dto.marketValue().total());
    assertTrue(dto.canSubscribe());
    assertFalse(dto.canRedeem());
  }
}
