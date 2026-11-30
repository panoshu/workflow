package com.alpha.kernel.domain.spi;

import com.alpha.kernel.domain.model.ApplyOrder;
import com.alpha.kernel.domain.model.ProcessRule;
import com.alpha.kernel.domain.model.StepExecutionModels;
import java.util.List;
import java.util.Map;

/**
 * 业务流程步骤扩展点（SPI）：
 * 引擎内置通用步骤（表单解析、外部校验、材料收集、审批、受理回执），
 * 各业务线只需实现此接口并注册为 Spring Bean，即可在 YAML ProcessProfile.steps 中自由编排。
 */
public interface ProcessStepHandler {

  /**
   * 唯一步骤编码，对应 YAML 配置中的 steps 列表元素。
   */
  String stepCode();

  /**
   * 执行或唤醒当前步骤。
   */
  StepOutcome execute(StepContext context);

  /**
   * 当用户点击“上一步”回退经过或离开该步骤时触发的清理/补偿钩子（默认空实现）。
   */
  default void onRollback(StepContext context) {}

  /**
   * 传递给步骤处理器的只读上下文视图
   */
  record StepContext(
      ApplyOrder order,
      ProcessRule rule,
      String actorId,
      TriggerMode triggerMode,
      Map<String, Object> inputs) {

    @SuppressWarnings("unchecked")
    public <T> T getAttribute(String key, Class<T> type) {
      Object val = order.attributes().get(key);
      return val == null ? null : type.cast(val);
    }

    @SuppressWarnings("unchecked")
    public <T> T getInput(String key, Class<T> type) {
      Object val = inputs.get(key);
      return val == null ? null : type.cast(val);
    }
  }

  enum TriggerMode {
    /** 自动进入该步骤执行 */
    AUTO_ENTER,
    /** 前端用户提交人工操作后恢复执行 */
    HUMAN_ADVANCE,
    /** 外部领域事件到达后异步唤醒执行 */
    ASYNC_RESUME
  }

  /**
   * 步骤执行结果密封接口（4 种正交状态流转指令）
   */
  sealed interface StepOutcome {
    Map<String, Object> outputs();

    /** 1. 本步骤已完成，将 outputs 写入黑板并立即自动推进到配置的下一步 */
    record Proceed(Map<String, Object> outputs) implements StepOutcome {}

    /** 2. 挂起等待前端人工处理（持久化 pendingAction，等待前端查询快照并调用 advance） */
    record SuspendForHuman(
        StepExecutionModels.HumanActionSpec action, Map<String, Object> outputs)
        implements StepOutcome {}

    /** 3. 挂起等待异步事件唤醒（如大文件解析或外部核心异步回调） */
    record SuspendForAsync(String expectedEventType, Map<String, Object> outputs)
        implements StepOutcome {}

    /** 4. 业务规则阻断，停留在当前步骤提示用户修正后重试 */
    record Block(List<String> blockerMessages, String errorFileId, Map<String, Object> outputs)
        implements StepOutcome {}

    static StepOutcome proceed() {
      return new Proceed(Map.of());
    }

    static StepOutcome proceed(Map<String, Object> outputs) {
      return new Proceed(outputs == null ? Map.of() : Map.copyOf(outputs));
    }

    static StepOutcome suspendForHuman(StepExecutionModels.HumanActionSpec action) {
      return new SuspendForHuman(action, Map.of());
    }

    static StepOutcome suspendForHuman(
        StepExecutionModels.HumanActionSpec action, Map<String, Object> outputs) {
      return new SuspendForHuman(action, outputs == null ? Map.of() : Map.copyOf(outputs));
    }

    static StepOutcome suspendForAsync(String expectedEventType, Map<String, Object> outputs) {
      return new SuspendForAsync(
          expectedEventType, outputs == null ? Map.of() : Map.copyOf(outputs));
    }

    static StepOutcome block(List<String> blockers, String errorFileId) {
      return new Block(
          blockers == null ? List.of() : List.copyOf(blockers), errorFileId, Map.of());
    }
  }
}
