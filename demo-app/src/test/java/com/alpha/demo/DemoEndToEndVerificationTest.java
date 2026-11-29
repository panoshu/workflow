package com.alpha.demo;

import com.alpha.core.observability.api.BusinessIdValidator;
import com.alpha.core.page.PageResult;
import com.alpha.core.web.api.ApiResult;
import com.alpha.demo.handler.PortfolioApplyEventHandler;
import com.alpha.external.api.TradeQueryApi;
import com.alpha.external.api.dto.PortfolioItemDTO;
import com.alpha.external.api.dto.PortfolioQueryDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DisplayName("demo-app 端到端全链路验证（含领域事件顺序发布与消费）")
class DemoEndToEndVerificationTest {

  @Autowired
  private MockMvc mockMvc;
  @Autowired
  private PortfolioApplyEventHandler eventHandler;
  @Autowired
  private JdbcClient jdbcClient;

  @MockitoBean
  private TradeQueryApi tradeQueryApi;

  @BeforeEach
  void setUp() {
    eventHandler.clearAuditTrail();
    jdbcClient.sql("DELETE FROM domain_event_outbox").update();
    jdbcClient.sql("DELETE FROM domain_event_consumed").update();
  }

  @Test
  @DisplayName("全流程串联：校验异常 -> 创建批次 -> 创建申请单并外部查询 -> 领域事件按序消费 -> 异常兜底")
  void shouldVerifyCompleteLifecycle() throws Exception {
    // 1. 验证 Bean Validation + GlobalExceptionHandler（空 portfolioCode 统一包装为 ApiResult 400）
    mockMvc
        .perform(
            post("/api/v1/demo/portfolios/batches")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"portfolioCode\":\"\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.isSuccess").value(false));

    // 2. 创建批次（不传 X-Business-Id），验证后端生成 BAT... 并自动回写响应头
    MvcResult batchResult =
        mockMvc
            .perform(
                post("/api/v1/demo/portfolios/batches")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"portfolioCode\":\"PF-888\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.isSuccess").value(true))
            .andExpect(header().exists(BusinessIdValidator.HEADER_NAME))
            .andReturn();

    String batchId = batchResult.getResponse().getHeader(BusinessIdValidator.HEADER_NAME);
    assertThat(batchId).startsWith("BAT");

    // 3. 携带批次号创建申请单，并调用外部 TradeQueryApi.queryPortfolioBalance
    PortfolioItemDTO mockItem =
        new PortfolioItemDTO(
            "ACC-001",
            "核心配置账户",
            "PF-888",
            "稳健收益组合",
            "2026-11-28",
            new PortfolioItemDTO.LockStatusDTO(false, false),
            new PortfolioItemDTO.SharesInfoDTO(
                new BigDecimal("10000"), new BigDecimal("8000"), new BigDecimal("2000")),
            new PortfolioItemDTO.NetValueInfoDTO(new BigDecimal("1.2500"), "2026-11-28"),
            new PortfolioItemDTO.MarketValueInfoDTO(
                new BigDecimal("12500.00"), new BigDecimal("10000.00"), new BigDecimal("2500.00")),
            true,
            true);

    PageResult<PortfolioItemDTO> mockPage = new PageResult<>(List.of(mockItem), 1L, 1, 20);
    when(tradeQueryApi.queryPortfolioBalance(any(PortfolioQueryDTO.class)))
        .thenReturn(ApiResult.success(mockPage));

    MvcResult applyResult =
        mockMvc
            .perform(
                post("/api/v1/demo/portfolios/batches/{batchId}/applies", batchId)
                    .header(BusinessIdValidator.HEADER_NAME, batchId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"portfolioCode\":\"PF-888\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.isSuccess").value(true))
            .andExpect(jsonPath("$.data.parentBatchId").value(batchId))
            .andExpect(jsonPath("$.data.totalItems").value(1))
            .andExpect(jsonPath("$.data.items[0].portfolioNo").value("PF-888"))
            .andReturn();

    // 验证响应头已自动刷新为最新的子申请单 ID（APP...）
    String applyId = applyResult.getResponse().getHeader(BusinessIdValidator.HEADER_NAME);
    assertThat(applyId).startsWith("APPLY");
    verify(tradeQueryApi).queryPortfolioBalance(any(PortfolioQueryDTO.class));

    // 3.1 验证聚合根产生的两个领域事件严格按 1 -> 2 顺序异步消费，且消费者上下文自动恢复为 aggregateId
    await()
        .atMost(5, TimeUnit.SECONDS)
        .untilAsserted(
            () ->
                assertThat(eventHandler.getConsumedAuditTrail())
                    .containsExactly(
                        "1:ApplyCreated:" + applyId + ":" + applyId,
                        "2:BalanceQueried:" + applyId + ":" + applyId));

    // 3.2 验证 Outbox 表 2 条记录均已变为 SENT，且幂等去重表已落库 2 条记录
    Integer sentCount =
        jdbcClient
            .sql("SELECT COUNT(*) FROM domain_event_outbox WHERE business_id = :biz AND status = 'SENT'")
            .param("biz", applyId)
            .query(Integer.class)
            .single();
    Integer consumedCount =
        jdbcClient
            .sql("SELECT COUNT(*) FROM domain_event_consumed WHERE business_id = :biz")
            .param("biz", applyId)
            .query(Integer.class)
            .single();
    assertThat(sentCount).isEqualTo(2);
    assertThat(consumedCount).isEqualTo(2);

    // 4. 携带申请单号请求异常接口，验证 GlobalExceptionHandler 捕获异常后仍保留 X-Business-Id
    mockMvc
        .perform(
            get("/api/v1/demo/portfolios/simulate-error")
                .header(BusinessIdValidator.HEADER_NAME, applyId))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.isSuccess").value(false))
        .andExpect(header().string(BusinessIdValidator.HEADER_NAME, applyId));
  }
}
