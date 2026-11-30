package com.alpha.kernel.application.service;

import com.alpha.kernel.domain.model.KernelEnums;

import java.util.List;
import java.util.Map;

/**
 * 面向前端的人工介入状态快照：告诉前端当前处于哪一步、需要用户做什么动作、展示什么配置与提示。
 */
public record ProcessSnapshot(
    String applyId,
    String batchId,
    String bizType,
    String planCode,
    KernelEnums.ApplyStatus status,
    KernelEnums.HumanActionType nextHumanAction,
    String parsedDataFileId,
    String errorReportFileId,
    List<String> blockerMessages,
    List<String> warningMessages,
    boolean warningsConfirmed,
    List<String> requiredMaterials,
    List<String> uploadedMaterialFileIds,
    List<String> currentEligibleApprovers,
    String acceptanceNo,
    String receiptFileId,
    Map<String, Object> uiSchema
) {
}
