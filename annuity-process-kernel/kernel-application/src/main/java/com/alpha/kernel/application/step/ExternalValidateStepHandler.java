package com.alpha.kernel.application.step;

import com.alpha.kernel.domain.model.StepExecutionModels;
import com.alpha.kernel.domain.port.KernelPorts;
import com.alpha.kernel.domain.spi.ProcessStepHandler;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 内置步骤：外部核心业务规则校验（stepCode = EXTERNAL_VALIDATE）。
 * - 命中阻断规则 -> Block 停留在当前步骤；
 * - 命中提示规则且未确认 -> SuspendForHuman(CONFIRM_WARNINGS)；
 * - 校验通过或用户已提交确认 -> Proceed 自动进入下一步。
 */
@Component
public class ExternalValidateStepHandler implements ProcessStepHandler {

  public static final String STEP_CODE = "EXTERNAL_VALIDATE";

  private final KernelPorts.ExternalBusinessPort externalPort;

  public ExternalValidateStepHandler(KernelPorts.ExternalBusinessPort externalPort) {
    this.externalPort = externalPort;
  }

  @Override
  public String stepCode() {
    return STEP_CODE;
  }

  @Override
  public StepOutcome execute(StepContext context) {
    // 若用户刚在前端点击“确认提示信息”推进，直接放行
    if (context.triggerMode() == TriggerMode.HUMAN_ADVANCE
        && Boolean.TRUE.equals(context.getInput("warningsConfirmed", Boolean.class))) {
      return StepOutcome.proceed(Map.of("warningsConfirmed", true));
    }

    KernelPorts.ValidationOutcome outcome = externalPort.validateBusiness(context.order());
    List<String> blockers = outcome.blockers() == null ? List.of() : outcome.blockers();
    List<String> warnings = outcome.warnings() == null ? List.of() : outcome.warnings();

    if (!blockers.isEmpty()) {
      return StepOutcome.block(blockers, null);
    }

    if (!warnings.isEmpty()) {
      StepExecutionModels.HumanActionSpec action =
          new StepExecutionModels.HumanActionSpec(
              "CONFIRM_WARNINGS",
              "业务校验存在提示信息",
              "请核对以下业务提示信息并确认是否继续办理",
              warnings,
              null,
              Map.of());
      return StepOutcome.suspendForHuman(
          action, Map.of("warningMessages", warnings, "warningsConfirmed", false));
    }

    return StepOutcome.proceed(Map.of("warningMessages", List.of(), "warningsConfirmed", true));
  }

  @Override
  public void onRollback(StepContext context) {
    context.order().putAttributes(Map.of("warningsConfirmed", false));
  }
}
