package com.alpha.demo.web;

import com.alpha.core.web.api.ApiResult;
import com.alpha.demo.domain.BatchId;
import com.alpha.demo.service.ApplyCreationResult;
import com.alpha.demo.service.PortfolioDemoService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.service.annotation.PostExchange;

@Slf4j
@RestController
@RequestMapping("/demo/portfolios")
@RequiredArgsConstructor
public class PortfolioDemoController {

  private final PortfolioDemoService demoService;

  /**
   * 1. 创建批次：前端不传 X-Business-Id，观察响应头自动回写 BAT...
   */
  @PostMapping("/batches")
  public ApiResult<String> createBatch(@Valid @RequestBody CreateBatchRequest req) {
    String batchId = demoService.createBatch(req.portfolioCode());
    return ApiResult.success(batchId);
  }

  /**
   * 2. 基于批次创建申请单并调用外部 queryPortfolioBalance：
   * 前端传 X-Business-Id: BAT...，观察响应头自动刷新为 APP...，且所有阶段日志正确染色
   */
  @PostMapping("/batches/{batchId}/applies")
  public ApiResult<ApplyCreationResult> createApply(
      @PathVariable("batchId") String batchId, @Valid @RequestBody CreateBatchRequest req) {
    ApplyCreationResult result =
        demoService.createApplyAndQueryBalance(BatchId.of(batchId), req.portfolioCode());
    return ApiResult.success(result);
  }

  @PostExchange("/batches/{batchId}/mock")
  public ApiResult<ApplyCreationResult> createApplyWithMockBalance(
      @PathVariable("batchId") String batchId, @Valid @RequestBody CreateBatchRequest req) {
    return ApiResult.success(demoService.createApplyWithMockBalance(BatchId.of(batchId), req.portfolioCode()));
  }

  /**
   * 3. 验证全局异常处理（携带 X-Business-Id 触发异常，观察错误日志与响应头是否保留业务ID）
   */
  @GetMapping("/simulate-error")
  public ApiResult<Void> simulateError() {
    log.info("即将触发模拟业务异常");
    throw new IllegalStateException("模拟组合查询异常，验证 GlobalExceptionHandler 与 BusinessId 联动");
  }

  public record CreateBatchRequest(@NotBlank(message = "组合代码不能为空") String portfolioCode) {
  }
}
