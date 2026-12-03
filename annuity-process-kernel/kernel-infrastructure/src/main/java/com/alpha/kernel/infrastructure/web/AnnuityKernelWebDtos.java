package com.alpha.kernel.infrastructure.web;

import com.alpha.kernel.application.service.ProcessSnapshot;
import com.alpha.kernel.domain.model.KernelEnums;

import java.util.List;
import java.util.Map;

public final class AnnuityKernelWebDtos {
  private AnnuityKernelWebDtos() {
  }

  public record CreateBatchRequest(
      String bizType,
      String customerCode,
      String productCode,
      String planCode,
      KernelEnums.OperationMode operationMode,
      String accountManagerCode) {
  }

  public record BatchCreatedResponse(String batchId, String bizType, String status) {
  }

  public record StartAppliesRequest(
      Map<String, Map<String, Object>> planToInitialAttributes) {
  }

  public record TransitionRequest(
      KernelEnums.TransitionDirection direction, Map<String, Object> inputs) {
  }

  public record CancelBatchRequest(String reason) {
  }

  public record ApprovalPreviewRequest(
      String bizType,
      String customerCode,
      String productCode,
      String planCode,
      KernelEnums.OperationMode operationMode,
      String accountManagerCode) {
  }

  public record RerouteApprovalRequest(String reason) {
  }

  public record BatchDetailResponse(
      String batchId,
      String bizType,
      String customerCode,
      String productCode,
      String planCode,
      String status,
      int totalCount,
      int completedCount,
      int failedCount,
      String cancelReason,
      List<ProcessSnapshot> applies) {
  }

  public record IssueFormUploadRequest(
      String batchId, String bizType, String customerCode) {
  }

  public record IssueMaterialUploadRequest(
      String applyId, String bizType, int maxCount) {
  }
}
