package com.alpha.demo.service;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.BusinessIdContext;
import com.alpha.core.observability.api.WithBusinessId;
import com.alpha.core.observability.api.WithBusinessId.ScopeMode;
import com.alpha.core.page.PageResult;
import com.alpha.core.web.api.ApiResult;
import com.alpha.demo.domain.ApplyAggregate;
import com.alpha.demo.domain.ApplyId;
import com.alpha.demo.domain.BatchId;
import com.alpha.external.api.TradeQueryApi;
import com.alpha.external.api.dto.PortfolioItemDTO;
import com.alpha.external.api.dto.PortfolioQueryDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class PortfolioDemoService {

  private final BusinessIdContext businessIdContext;
  private final TradeQueryApi tradeQueryApi;
  private final DomainEventPublisher domainEventPublisher;
  private final IdGenerator idGenerator;

  /**
   * 用法 1（声明式返回值绑定）：方法生成 BatchId 后自动绑定到当前 HTTP 请求生命周期。
   * 业务代码零侵入，响应头自动回写 X-Business-Id。
   */
  @WithBusinessId(value = "#result", mode = ScopeMode.REQUEST)
  public BatchId createBatch(String portfolioCode) {
    BatchId batchId = idGenerator.nextId(BatchId.class, "BAT");
    businessIdContext.bindToRequest(batchId);
    log.info("【用法1-创建批次】portfolioCode={}, generatedBatchId={}", portfolioCode, batchId.value());
    log.info("【用法1-测试ID】portfolioCode={}, tempBatchId={}", portfolioCode, idGenerator.nextId(IdAlgorithm.SEGMENT, "ORDER"));
    return batchId;
  }

  /**
   * 用法 2（请求级平铺绑定 bindToRequest）：方法内部中途生成子业务 ID 后直接绑定当前请求。
   * 无需嵌套 Lambda，后续所有步骤（异步线程、下游 RestClient 调用、甚至异常捕获）均自动携带新的 ApplyId。
   */
  @Transactional(rollbackFor = Exception.class)
  public ApplyCreationResult createApplyAndQueryBalance(BatchId batchId, String portfolioCode) {
    log.info("【用法2-校验父批次】入站上下文={}", businessIdContext.current().orElse("-"));

    // 1. 生成子申请单 ID 并覆盖绑定到当前请求（替代原先的 bindToRequest + callWith 双重嵌套）
    ApplyId applyId = idGenerator.nextId(ApplyId.class);
    businessIdContext.bindToRequest(applyId);
    log.info(
        "【用法2-已切换子申请单】parentBatchId={}, 当前上下文={}",
        batchId.value(),
        businessIdContext.current().orElse("-"));

    // 2. 构建聚合根并触发 @Async 异步审计（OtelContextTaskDecorator 自动继承 ApplyId）
    ApplyAggregate apply = ApplyAggregate.create(applyId, batchId, portfolioCode);
    asyncAuditLog(portfolioCode);

    // 3. 跨服务调用 external-service（RestClient 出站拦截器自动透传 X-Business-Id: APPLY...）
    PortfolioQueryDTO query =
        PortfolioQueryDTO.of("WEB", "T0001", "张三", "CUST000001", "PLAN000001", "PRD001", 1, 20);
    log.info("【用法2-调用外部服务】开始查询组合余额, query={}", query);
    ApiResult<PageResult<PortfolioItemDTO>> response = tradeQueryApi.queryPortfolioBalance(query);
    if (response == null) {
      throw new IllegalStateException("查询组合余额失败: 外部交易服务无响应");
    }

    PageResult<PortfolioItemDTO> pageData = response.requireData();
    List<PortfolioItemDTO> items = pageData.records();

    // 4. 记录核验结果并同事务写入 Outbox（事务提交后按 ApplyId 串行投递 MQ）
    apply.recordBalanceVerification(items);
    domainEventPublisher.publishFrom(apply);

    log.info("【用法2-外部服务返回】总记录数={}", pageData.total());
    return new ApplyCreationResult(
        batchId.value(), applyId.value(), portfolioCode, pageData.total(), items);
  }

  /**
   * 用法 3（本地模拟闭环）：跳过外部服务依赖，专注验证聚合根领域事件与 Outbox 顺序投递。
   */
  @Transactional(rollbackFor = Exception.class)
  public ApplyCreationResult createApplyWithMockBalance(BatchId batchId, String portfolioCode) {
    log.info(
        "【用法3-事件专项演示】parentBatchId={}, 入站上下文={}",
        batchId.value(),
        businessIdContext.current().orElse("-"));

    ApplyId applyId = idGenerator.nextId(ApplyId.class);
    businessIdContext.bindToRequest(applyId);

    ApplyAggregate apply = ApplyAggregate.create(applyId, batchId, portfolioCode);
    List<PortfolioItemDTO> mockItems = buildMockPortfolioItems(portfolioCode);

    apply.recordBalanceVerification(mockItems);
    domainEventPublisher.publishFrom(apply);

    log.info("【用法3-事件专项演示】已登记并发布 2 个有序领域事件, aggregateId={}", applyId.value());
    return new ApplyCreationResult(
        batchId.value(), applyId.value(), portfolioCode, mockItems.size(), mockItems);
  }

  /**
   * 用法 4（局部作用域隔离 runWith）：适合单个批次内循环处理多个子申请单，防止子项之间上下文互相污染。
   */
  public List<String> batchProcessApplies(BatchId batchId, List<String> portfolioCodes) {
    log.info(
        "【用法4-批量处理开始】batchId={}, 当前外层上下文={}",
        batchId.value(),
        businessIdContext.current().orElse("-"));

    List<String> results = new ArrayList<>(portfolioCodes.size());
    for (String code : portfolioCodes) {
      ApplyId subApplyId = idGenerator.nextId(ApplyId.class);
      // 仅在当前迭代 Lambda 内切换为 subApplyId，退出后自动恢复为外层 batchId
      businessIdContext.runWith(
          subApplyId,
          () -> {
            log.info(
                "【用法4-处理子项】portfolioCode={}, 当前局部上下文={}",
                code,
                businessIdContext.current().orElse("-"));
            results.add(subApplyId.value());
          });
    }

    log.info("【用法4-批量处理结束】已自动恢复外层上下文={}", businessIdContext.current().orElse("-"));
    return results;
  }

  /**
   * 用法 5（声明式入参绑定）：适合内部方法或 MQ 消费者入口，退出方法自动恢复外层上下文。
   */
  @WithBusinessId("#aggregateId")
  public void auditExistingApply(ApplyId applyId) {
    log.info("【用法5-入参注解审计】当前上下文={}", businessIdContext.current().orElse("-"));
  }

  @Async
  public void asyncAuditLog(String portfolioCode) {
    log.info(
        "【异步线程审计】自动继承业务ID成功, portfolioCode={}, 当前上下文={}",
        portfolioCode,
        businessIdContext.current().orElse("-"));
  }

  private List<PortfolioItemDTO> buildMockPortfolioItems(String portfolioCode) {
    String today = LocalDate.now().toString();
    return List.of(
        new PortfolioItemDTO(
            "ACC-MOCK-001",
            "演示专用账户",
            portfolioCode,
            "模拟稳健组合",
            today,
            new PortfolioItemDTO.LockStatusDTO(false, false),
            new PortfolioItemDTO.SharesInfoDTO(
                new BigDecimal("10000"), new BigDecimal("10000"), BigDecimal.ZERO),
            new PortfolioItemDTO.NetValueInfoDTO(new BigDecimal("1.2000"), today),
            new PortfolioItemDTO.MarketValueInfoDTO(
                new BigDecimal("12000.00"), new BigDecimal("12000.00"), BigDecimal.ZERO),
            true,
            true));
  }
}
