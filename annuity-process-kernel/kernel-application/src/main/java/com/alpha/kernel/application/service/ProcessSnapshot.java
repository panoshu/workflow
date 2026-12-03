package com.alpha.kernel.application.service;

import com.alpha.kernel.domain.model.StepExecutionModels;

import java.util.List;
import java.util.Map;

/**
 * 面向前端的通用步骤引擎状态快照（支持前端拉取当前停留步骤、人工交互指令与全链路执行轨迹）。
 */
public record ProcessSnapshot(
    String applyId,
    String batchId,
    String bizType,
    String planCode,
    List<String> configuredSteps,
    int currentStepIndex,
    String currentStepCode,
    StepExecutionModels.OrderLifecycleStatus status,
    StepExecutionModels.HumanActionSpec pendingAction,
    String waitingEventType,
    String acceptanceNo,
    Map<String, Object> attributes,
    List<StepExecutionModels.StepTrail> trails,
    Map<String, Object> uiSchema) {
}
