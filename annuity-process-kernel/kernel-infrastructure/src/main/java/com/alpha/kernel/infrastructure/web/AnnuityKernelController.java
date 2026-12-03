package com.alpha.kernel.infrastructure.web;

import com.alpha.core.captcha.RequireHumanVerify;
import com.alpha.core.web.api.ApiResult;
import com.alpha.kernel.application.approval.ApprovalGovernanceService;
import com.alpha.kernel.application.approval.ApprovalPathPreviewService;
import com.alpha.kernel.application.port.FileTransferPort;
import com.alpha.kernel.application.port.OperatorContextPort;
import com.alpha.kernel.application.service.ProcessEngineService;
import com.alpha.kernel.application.service.ProcessSnapshot;
import com.alpha.kernel.domain.model.BusinessBatch;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 业务流程内核通用 REST API 控制器：
 * 引入 starter 后自动暴露标准流程编排、快照查询与文件传输凭证接口，业务服务无需重复编写。
 * 可通过配置 {@code alpha.kernel.web.enabled=false} 关闭。
 */
@RestController
@RequestMapping("${alpha.kernel.web.base-path:/api/v1/annuity}")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(
    prefix = "alpha.kernel.web",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
public class AnnuityKernelController {

  private final ProcessEngineService engineService;
  private final FileTransferPort fileTransferPort;
  private final OperatorContextPort operatorContextPort;
  private final JdbcClient jdbcClient;
  private final ApprovalPathPreviewService approvalPathPreviewService;
  private final ApprovalGovernanceService approvalGovernanceService;

  public AnnuityKernelController(
      ProcessEngineService engineService,
      FileTransferPort fileTransferPort,
      OperatorContextPort operatorContextPort,
      JdbcClient jdbcClient,
      ApprovalPathPreviewService approvalPathPreviewService,
      ApprovalGovernanceService approvalGovernanceService) {
    this.engineService = engineService;
    this.fileTransferPort = fileTransferPort;
    this.operatorContextPort = operatorContextPort;
    this.jdbcClient = jdbcClient;
    this.approvalPathPreviewService = approvalPathPreviewService;
    this.approvalGovernanceService = approvalGovernanceService;
  }

  // ==================== 1. 批次生命周期接口 ====================

  @PostMapping("/batches")
  public ApiResult<AnnuityKernelWebDtos.BatchCreatedResponse> createBatch(
      @RequestBody AnnuityKernelWebDtos.CreateBatchRequest req) {
    BusinessBatch batch =
        engineService.createBatch(
            req.bizType(),
            req.customerCode(),
            req.productCode(),
            req.planCode(),
            req.operationMode(),
            req.accountManagerCode(),
            operatorContextPort.currentOperatorId());
    return ApiResult.success(
        new AnnuityKernelWebDtos.BatchCreatedResponse(
            batch.id().value(), batch.bizType(), batch.status().name()));
  }

  @PostMapping("/batches/{batchId}/start")
  public ApiResult<List<ProcessSnapshot>> startApplies(
      @PathVariable String batchId,
      @RequestBody AnnuityKernelWebDtos.StartAppliesRequest req) {
    return ApiResult.success(
        engineService.startAppliesFromSplits(batchId, req.planToInitialAttributes()));
  }

  @GetMapping("/batches/{batchId}")
  public ApiResult<AnnuityKernelWebDtos.BatchDetailResponse> getBatchDetail(
      @PathVariable String batchId) {
    BusinessBatch batch = engineService.getBatch(batchId);
    List<ProcessSnapshot> applies = engineService.getBatchSnapshots(batchId);
    return ApiResult.success(
        new AnnuityKernelWebDtos.BatchDetailResponse(
            batch.id().value(),
            batch.bizType(),
            batch.customerCode(),
            batch.productCode(),
            batch.planCode(),
            batch.status().name(),
            batch.applyIds().size(),
            batch.completedApplyIds().size(),
            batch.failedApplyIds().size(),
            batch.cancelReason(),
            applies));
  }

  @PostMapping("/batches/{batchId}/cancel")
  public ApiResult<Void> cancelBatch(
      @PathVariable String batchId,
      @RequestBody(required = false) AnnuityKernelWebDtos.CancelBatchRequest req) {
    String reason = req != null && req.reason() != null ? req.reason() : "用户主动整批作废";
    engineService.cancelBatch(batchId, operatorContextPort.currentOperatorId(), reason);
    return ApiResult.success(null);
  }

  // ==================== 2. 受理单快照与步骤流转接口 ====================

  @GetMapping("/applies/{applyId}/timeline")
  public ApiResult<List<Map<String, Object>>> getApplyTimeline(@PathVariable String applyId) {
    List<Map<String, Object>> events = jdbcClient.sql(
            "SELECT event_id, event_type, payload, occurred_at, status FROM domain_event_outbox WHERE business_id = :aid ORDER BY id ASC")
        .param("aid", applyId)
        .query((rs, n) -> Map.<String, Object>of(
            "eventId", rs.getString("event_id"),
            "eventType", rs.getString("event_type"),
            "payload", rs.getString("payload"),
            "occurredAt", rs.getTimestamp("occurred_at").toInstant().toString(),
            "status", rs.getString("status")))
        .list();
    return ApiResult.success(events);
  }

  @GetMapping("/applies/{applyId}")
  public ApiResult<ProcessSnapshot> getApplySnapshot(@PathVariable String applyId) {
    return ApiResult.success(engineService.getSnapshot(applyId));
  }

  @PostMapping("/applies/{applyId}/transition")
  public ApiResult<ProcessSnapshot> transition(
      @PathVariable String applyId,
      @RequestBody AnnuityKernelWebDtos.TransitionRequest req) {
    return ApiResult.success(
        engineService.advance(
            applyId,
            req.direction(),
            req.inputs(),
            operatorContextPort.currentOperatorId()));
  }

  // ==================== 3. 通用文件上传/下载一次性 Token 凭证接口 ====================

  @RequireHumanVerify(scene = "FILE_UPLOAD")
  @PostMapping("/files/form-upload-token")
  public ApiResult<FileTransferPort.TransferCredential> issueFormUploadToken(
      @RequestBody AnnuityKernelWebDtos.IssueFormUploadRequest req) {
    return ApiResult.success(
        fileTransferPort.issueFormUploadToken(
            req.batchId(),
            req.bizType(),
            req.customerCode(),
            operatorContextPort.currentOperatorId()));
  }

  @RequireHumanVerify(scene = "FILE_UPLOAD")
  @PostMapping("/files/material-upload-token")
  public ApiResult<FileTransferPort.TransferCredential> issueMaterialUploadToken(
      @RequestBody AnnuityKernelWebDtos.IssueMaterialUploadRequest req) {
    return ApiResult.success(
        fileTransferPort.issueMaterialUploadToken(
            req.applyId(),
            req.bizType(),
            operatorContextPort.currentOperatorId(),
            req.maxCount()));
  }

  @RequireHumanVerify(scene = "FILE_DOWNLOAD")
  @GetMapping("/files/{fileId}/download-token")
  public ApiResult<FileTransferPort.TransferCredential> issueDownloadToken(
      @PathVariable String fileId) {
    return ApiResult.success(
        fileTransferPort.issueDownloadToken(fileId, operatorContextPort.currentOperatorId()));
  }

  // ==================== 4. 审批路径预览、运行时进度与总部重算治理接口 ====================

  @PostMapping("/applies/approval-preview")
  public ApiResult<ApprovalPathPreviewService.ApprovalPathView> previewApprovalPath(
      @RequestBody AnnuityKernelWebDtos.ApprovalPreviewRequest req) {
    return ApiResult.success(
        approvalPathPreviewService.previewBeforeSubmit(
            new ApprovalPathPreviewService.PreviewRequest(
                req.bizType(),
                req.customerCode(),
                req.productCode(),
                req.planCode(),
                req.operationMode(),
                req.accountManagerCode(),
                operatorContextPort.currentOperatorId())));
  }

  @GetMapping("/applies/{applyId}/approval-path")
  public ApiResult<ApprovalPathPreviewService.ApprovalPathView> getRuntimeApprovalPath(
      @PathVariable String applyId) {
    return ApiResult.success(approvalPathPreviewService.getRuntimePathView(applyId));
  }

  @PostMapping("/applies/{applyId}/approval/reroute")
  public ApiResult<ApprovalPathPreviewService.ApprovalPathView> rerouteInTransitApproval(
      @PathVariable String applyId,
      @RequestBody(required = false) AnnuityKernelWebDtos.RerouteApprovalRequest req) {
    String reason = req != null ? req.reason() : null;
    return ApiResult.success(
        approvalGovernanceService.rerouteInTransitApproval(
            applyId, operatorContextPort.currentOperatorId(), reason));
  }
}
