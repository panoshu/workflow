package com.alpha.demo.service;

import com.alpha.core.event.api.DomainEventPublisher;
import com.alpha.core.identifier.api.IdGenerator;
import com.alpha.core.observability.api.BusinessIdContext;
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
   * 阶段 1：创建批次（生成父 BusinessId）
   */
  public String createBatch(String portfolioCode) {
//    String batchId = generateId("BAT");
    BatchId batchId = idGenerator.nextId(BatchId.class, "BAT");
    return businessIdContext.callWith(
        batchId,
        () -> {
          log.info(
              "【阶段1-创建批次】portfolioCode={}, 当前上下文={}",
              portfolioCode,
              businessIdContext.currentAs(BatchId::new).map(BatchId::value).orElse("-"));
          return batchId.value();
        });
  }

  /**
   * 阶段 2：在已有批次下创建申请单（父子 BusinessId 切换 + 外部持仓余额查询 + 聚合根事件同事务有序发布）
   */
  @Transactional(rollbackFor = Exception.class)
  public ApplyCreationResult createApplyAndQueryBalance(BatchId batchId, String portfolioCode) {
    log.info("【阶段2-校验父批次】准备校验批次归属, 当前上下文={}", businessIdContext.current().orElse("-"));

    ApplyId applyId = idGenerator.nextId(ApplyId.class);
    return businessIdContext.callWith(
        applyId,
        () -> {
          log.info(
              "【阶段2-已切换子申请单】parentBatchId={}, 当前上下文={}",
              batchId,
              businessIdContext.current().orElse("-"));

          // 1. 构建申请单聚合根（内部自动登记第 1 个事件: ApplyCreatedEvent）
          ApplyAggregate apply = ApplyAggregate.create(applyId, batchId, portfolioCode);

          // 2. 触发异步审计日志
          asyncAuditLog(portfolioCode);

          // 3. 调用外部交易系统查询组合余额
          PortfolioQueryDTO query = PortfolioQueryDTO.of(
              "WEB", "T0001", "张三", "CUST000001", "PLAN000001", "PRD001", 1, 20);
          log.info("【阶段2-调用外部服务】开始查询组合余额, query={}", query);
          ApiResult<PageResult<PortfolioItemDTO>> response =
              tradeQueryApi.queryPortfolioBalance(query);
          if (response == null) {
            throw new IllegalStateException("查询组合余额失败: 外部交易服务无响应");
          }
          PageResult<PortfolioItemDTO> pageData = response.requireData();
          List<PortfolioItemDTO> items = pageData.records();

          // 4. 聚合根记录余额核验结果（内部自动登记第 2 个事件: BalanceQueriedEvent）
          apply.recordBalanceVerification(items);

          // 5. 一行代码：按产生顺序将聚合根事件原子写入 Outbox，事务提交后自动按序串行投递
          domainEventPublisher.publishFrom(apply);

          log.info("【阶段2-外部服务返回】总记录数={}", pageData.total());
          return new ApplyCreationResult(
              batchId.value(), applyId.value(), portfolioCode, pageData.total(), items);
        });
  }

  /**
   * 专项演示方法：跳过外部交易系统调用，使用本地模拟持仓数据验证聚合根事件同事务发布与严格按序消费。
   */
  @Transactional(rollbackFor = Exception.class)
  public ApplyCreationResult createApplyWithMockBalance(BatchId batchId, String portfolioCode) {
    log.info("【事件专项演示】跳过外部服务调用, parentBatchId={}, 当前上下文={}",
        batchId, businessIdContext.current().orElse("-"));

    ApplyId applyId = idGenerator.nextId(ApplyId.class);
    return businessIdContext.callWith(
        applyId,
        () -> {
          // 1. 构建申请单聚合根（内部自动登记第 1 个事件: ApplyCreatedEvent）
          ApplyAggregate apply = ApplyAggregate.create(applyId, batchId, portfolioCode);

          // 2. 构造本地模拟持仓数据，跳过外部 RPC 调用
          List<PortfolioItemDTO> mockItems = List.of(
              new PortfolioItemDTO(
                  "ACC-MOCK-001",
                  "演示专用账户",
                  portfolioCode,
                  "模拟稳健组合",
                  LocalDate.now().toString(),
                  new PortfolioItemDTO.LockStatusDTO(false, false),
                  new PortfolioItemDTO.SharesInfoDTO(
                      new BigDecimal("10000"), new BigDecimal("10000"), BigDecimal.ZERO),
                  new PortfolioItemDTO.NetValueInfoDTO(
                      new BigDecimal("1.2000"), LocalDate.now().toString()),
                  new PortfolioItemDTO.MarketValueInfoDTO(
                      new BigDecimal("12000.00"), new BigDecimal("12000.00"), BigDecimal.ZERO),
                  true,
                  true));

          // 3. 聚合根记录余额核验结果（内部自动登记第 2 个事件: BalanceQueriedEvent）
          apply.recordBalanceVerification(mockItems);

          // 4. 同事务写入 Outbox，事务提交后自动按序串行投递
          domainEventPublisher.publishFrom(apply);

          log.info("【事件专项演示】已登记并发布 2 个有序领域事件, applyId={}", applyId.value());
          return new ApplyCreationResult(
              batchId.value(), applyId.value(), portfolioCode, mockItems.size(), mockItems);
        });
  }

  @Async
  public void asyncAuditLog(String portfolioCode) {
    log.info(
        "【异步线程审计】自动继承业务ID成功, portfolioCode={}, 当前上下文={}",
        portfolioCode,
        businessIdContext.current().orElse("-"));
  }

}
