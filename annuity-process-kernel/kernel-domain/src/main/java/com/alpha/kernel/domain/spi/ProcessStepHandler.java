package com.alpha.kernel.domain.spi;

import com.alpha.kernel.domain.model.ApplyOrder;
import com.alpha.kernel.domain.model.ProcessRule;
import com.alpha.kernel.domain.model.StepExecutionModels;

import java.util.List;
import java.util.Map;

/**
 * 业务流程步骤扩展点（SPI）：
 * <p>
 * 引擎内核默认内置了通用的基础设施与流转步骤（如表单解析 {@code FORM_PARSE}、外部校验 {@code EXTERNAL_VALIDATE}、
 * 材料收集 {@code MATERIAL_COLLECT}、多级审批 {@code APPROVAL}、外部核心受理 {@code SUBMIT_EXTERNAL}）。
 * <p>
 * <b>业务服务如何自定义步骤：</b>
 * <ol>
 *   <li>实现本接口并声明为 Spring {@code @Component} Bean；</li>
 *   <li>在 {@link #stepCode()} 中返回全局唯一的步骤编码（例如 {@code "ANNUITY_QUOTA_CHECK"}）；</li>
 *   <li>在对应业务类型/客户/产品/计划的 YAML {@code ProcessProfile.steps} 列表中配置该步骤编码，
 *       引擎在运行至该位置时将自动路由并回调本处理器。</li>
 * </ol>
 */
public interface ProcessStepHandler {

  /**
   * 唯一步骤编码，必须与 YAML 流程配置 {@code steps} 列表中的字符串完全一致。
   * 引擎启动时会自动扫描所有 {@link ProcessStepHandler} Bean 并建立注册表（重复编码会快速失败报错）。
   */
  String stepCode();

  /**
   * 标识当前步骤是否属于“前端人工交互节点”。
   * <ul>
   *   <li>{@code true}（默认）：表示该步骤需要用户在前端界面操作（如上传表单、确认提示、上传材料、审批）；</li>
   *   <li>{@code false}：表示该步骤为纯后台自动处理节点（如自动风控校验、自动试算）。</li>
   * </ul>
   * <b>作用：</b>当用户在后续步骤点击“上一步（PREV）”回退时，引擎会自动跳过所有 {@code isInteractive() == false}
   * 的纯自动步骤，直接定位到最近的前置人工交互节点停驻，避免回退后瞬间自动重跑又跳回原处。
   */
  default boolean isInteractive() {
    return true;
  }

  /**
   * 标识当前步骤执行后是否允许被“上一步（PREV）”回退撤销。
   * <ul>
   *   <li>{@code true}（默认）：允许用户退回至该步骤或越过该步骤向前回退；</li>
   *   <li>{@code false}：表示不可逆里程碑（例如已向外部核心系统提交受理并生成受理号），
   *       若回退路径包含此步骤，引擎将直接拒绝回退并抛出业务异常。</li>
   * </ul>
   */
  default boolean supportsRollback() {
    return true;
  }

  /**
   * 核心执行方法：当流程推进、唤醒或回退到达本步骤时由编排引擎调用。
   *
   * @param context 步骤执行上下文
   * @return 流程流转指令，决定引擎下一步动作（参见 {@link StepOutcome}）
   */
  StepOutcome execute(StepContext context);

  /**
   * 回退补偿钩子（可选重写）：当用户在后续步骤点击“上一步”回退，且回退路径经过或离开本步骤时，
   * 引擎会按逆序自动回调此方法（例如：退回审批步骤时自动作废进行中的审批单、清空已确认标记等）。
   */
  default void onRollback(StepContext context) {
  }

  /**
   * 触发当前步骤执行的原因枚举，步骤实现可根据不同模式编写分支逻辑：
   */
  enum TriggerMode {
    /**
     * 1. 流程正常向前推进时自动进入本步骤
     */
    AUTO_ENTER,
    /**
     * 2. 步骤此前挂起在 WAITING_HUMAN，前端用户提交操作数据后唤醒恢复执行
     */
    HUMAN_ADVANCE,
    /**
     * 3. 步骤此前挂起在 WAITING_ASYNC，后台异步任务/外部 MQ 领域事件到达后唤醒恢复执行
     */
    ASYNC_RESUME,
    /**
     * 4. 用户点击“上一步”或审批退回到达本人工交互节点（此时应直接返回 SuspendForHuman 展示界面，切勿用旧数据自动跳过）
     */
    ROLLBACK_LANDED
  }

  /**
   * 步骤执行结果密封接口（StepOutcome）：
   * 业务步骤通过返回以下 5 种标准指令之一，告诉编排引擎接下来该如何流转：
   */
  sealed interface StepOutcome {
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

    static StepOutcome rollbackToStep(
        int targetStepIndex, String reason, Map<String, Object> outputs) {
      return new RollbackToStep(
          targetStepIndex, reason, outputs == null ? Map.of() : Map.copyOf(outputs));
    }

    /**
     * 本步骤产生并希望写入受理单黑板（attributes）供后续步骤或前端快照读取的输出数据
     */
    Map<String, Object> outputs();

    /**
     * 1. 自动推进（Proceed）
     */
    record Proceed(Map<String, Object> outputs) implements StepOutcome {
    }

    /**
     * 2. 挂起等待人工介入（SuspendForHuman）
     */
    record SuspendForHuman(
        StepExecutionModels.HumanActionSpec action, Map<String, Object> outputs)
        implements StepOutcome {
    }

    /**
     * 3. 挂起等待异步事件（SuspendForAsync）
     */
    record SuspendForAsync(String expectedEventType, Map<String, Object> outputs)
        implements StepOutcome {
    }

    /**
     * 4. 业务规则阻断（Block）
     */
    record Block(List<String> blockerMessages, String errorFileId, Map<String, Object> outputs)
        implements StepOutcome {
    }

    /**
     * 5. 业务退回前置步骤（RollbackToStep，如审批退回申请人修改材料后重提）
     */
    record RollbackToStep(int targetStepIndex, String reason, Map<String, Object> outputs)
        implements StepOutcome {
    }
  }

  /**
   * 传递给步骤处理器的只读执行上下文。
   */
  record StepContext(
      ApplyOrder order,
      ProcessRule rule,
      String actorId,
      TriggerMode triggerMode,
      Map<String, Object> inputs) {

    /**
     * 从受理单通用属性黑板（跨步骤共享数据区）中读取指定类型的历史输出值
     */
    public <T> T getAttribute(String key, Class<T> type) {
      Object val = order.attributes().get(key);
      return val == null ? null : type.cast(val);
    }

    /**
     * 从本次前端提交或异步事件载荷中读取指定类型的输入值
     */
    public <T> T getInput(String key, Class<T> type) {
      Object val = inputs.get(key);
      return val == null ? null : type.cast(val);
    }
  }
}
