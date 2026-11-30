package com.alpha.demo.web;

import com.alpha.core.web.api.ApiResult;
import com.alpha.demo.domain.ApplyId;
import com.alpha.demo.domain.BatchId;
import com.alpha.demo.service.ApplyCreationResult;
import com.alpha.demo.service.PortfolioDemoService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 组合申请与业务 ID 传播演练控制器（v1）。
 *
 * <p>覆盖场景：
 * <ol>
 *   <li>场景 1（POST /batches）：入站无 X-Business-Id -> 声明式生成 BatchId 并绑定整条请求，响应头自动回写。</li>
 *   <li>场景 2（POST /batches/{batchId}/applies）：入站携带 BatchId -> 请求内切换为 ApplyId -> 跨服务 RestClient 传播 & 异常保留。</li>
 *   <li>场景 3（POST /batches/{batchId}/applies/mock）：跳过外部 RPC -> 演示本地聚合根事件同事务有序发布。</li>
 *   <li>场景 4（POST /batches/{batchId}/applies/batch-process）：演示同批次内多申请单循环处理时的局部作用域隔离（runWith）。</li>
 *   <li>场景 5（GET /applies/{aggregateId}/audit）：演示方法入参声明式绑定（@WithBusinessId）。</li>
 *   <li>场景 6（GET /simulate-error）：演示全局异常处理（GlobalExceptionHandler）保留业务 ID 与响应头。</li>
 * </ol>
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/demo/portfolios")
@RequiredArgsConstructor
public class PortfolioDemoController {

  private final PortfolioDemoService demoService;

  /**
   * 场景 1：创建批次（生成父级 BusinessId）。
   * 前端不传 X-Business-Id，服务端生成 BAT... 后自动绑定当前请求并写入响应头。
   */
  @PostMapping("/batches")
  public ApiResult<String> createBatch(@Valid @RequestBody CreateBatchRequest req) {
    BatchId batchId = demoService.createBatch(req.portfolioCode());
    return ApiResult.success(batchId.value());
  }

  /**
   * 场景 2：在指定批次下创建申请单，并跨服务调用 external-service 查询持仓余额。
   * 前端传入 X-Business-Id: BAT...，中途切换为 APPLY... 后透传给下游服务；即便下游报错，异常日志仍保留 APPLY...。
   */
  @PostMapping("/batches/{batchId}/applies")
  public ApiResult<ApplyCreationResult> createApply(
      @PathVariable("batchId") String batchId, @Valid @RequestBody CreateApplyRequest req) {
    ApplyCreationResult result =
        demoService.createApplyAndQueryBalance(BatchId.of(batchId), req.portfolioCode());
    return ApiResult.success(result);
  }

  /**
   * 场景 3：使用本地模拟持仓数据创建申请单，专项验证 Outbox 领域事件同事务按序发布与消费。
   */
  @PostMapping("/batches/{batchId}/applies-events")
  public ApiResult<ApplyCreationResult> createApplyWithMockBalance(
      @PathVariable("batchId") String batchId, @Valid @RequestBody CreateApplyRequest req) {
    ApplyCreationResult result =
        demoService.createApplyWithMockBalance(BatchId.of(batchId), req.portfolioCode());
    return ApiResult.success(result);
  }

  /**
   * 场景 4：批量处理多笔申请单，验证循环体内部局部作用域（runWith）的隔离与自动恢复能力。
   */
  @PostMapping("/batches/{batchId}/batch-process")
  public ApiResult<List<String>> batchProcessApplies(
      @PathVariable("batchId") String batchId, @Valid @RequestBody BatchProcessRequest req) {
    List<String> processedIds =
        demoService.batchProcessApplies(BatchId.of(batchId), req.portfolioCodes());
    return ApiResult.success(processedIds);
  }

  /**
   * 场景 5：根据已有申请单 ID 触发合规审计（演示入参注解 @WithBusinessId 绑定）。
   */
  @GetMapping("/applies/{applyId}/audit")
  public ApiResult<Void> auditApply(@PathVariable("applyId") String applyId) {
    demoService.auditExistingApply(ApplyId.of(applyId));
    return ApiResult.success();
  }

  /**
   * 场景 6：验证全局异常处理（携带 X-Business-Id 触发异常，观察 GlobalExceptionHandler 日志与响应头）。
   */
  @GetMapping("/simulate-error")
  public ApiResult<Void> simulateError() {
    log.info("即将触发模拟业务异常");
    throw new IllegalStateException("模拟组合查询异常，验证 GlobalExceptionHandler 与 BusinessId 联动");
  }

  public record CreateBatchRequest(@NotBlank(message = "组合代码不能为空") String portfolioCode) {
  }

  public record CreateApplyRequest(@NotBlank(message = "组合代码不能为空") String portfolioCode) {
  }

  public record BatchProcessRequest(
      @NotEmpty(message = "组合代码列表不能为空") List<@NotBlank String> portfolioCodes) {
  }
}
