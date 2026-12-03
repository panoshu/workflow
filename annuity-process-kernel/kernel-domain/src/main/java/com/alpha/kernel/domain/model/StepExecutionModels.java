package com.alpha.kernel.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 步骤编排引擎核心值对象与轨迹实体集合。
 */
public final class StepExecutionModels {
  private StepExecutionModels() {
  }

  /**
   * 受理单宏观生命周期状态（与具体步骤解耦）
   */
  public enum OrderLifecycleStatus {
    /**
     * 引擎自动推进中
     */
    RUNNING,
    /**
     * 挂起等待前端人工操作（拉取快照后渲染对应交互）
     */
    WAITING_HUMAN,
    /**
     * 挂起等待异步事件唤醒（如后台解析或外部核心办理）
     */
    WAITING_ASYNC,
    /**
     * 全流程正常办结
     */
    COMPLETED,
    /**
     * 已驳回或终止
     */
    REJECTED;

    public boolean isTerminal() {
      return this == COMPLETED || this == REJECTED;
    }

    public boolean isInTransit() {
      return this == RUNNING || this == WAITING_HUMAN || this == WAITING_ASYNC;
    }
  }

  /**
   * 挂起等待人工介入时的前端交互指引（持久化随快照返回给前端）
   */
  public record HumanActionSpec(
      String actionType,
      String title,
      String description,
      List<String> messages,
      String relatedFileId,
      Map<String, Object> extraData) {

    public static HumanActionSpec of(String actionType, String title, String description) {
      return new HumanActionSpec(actionType, title, description, List.of(), null, Map.of());
    }
  }

  /**
   * 步骤执行审计轨迹实体（记录每一步的进入、挂起、完成、阻断与回退）
   */
  public record StepTrail(
      int stepIndex,
      String stepCode,
      String action,
      String fromStatus,
      String toStatus,
      String actorId,
      String detail,
      Instant occurredAt) {
  }
}
