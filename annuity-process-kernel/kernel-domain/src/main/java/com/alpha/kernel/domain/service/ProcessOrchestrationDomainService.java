package com.alpha.kernel.domain.service;

import com.alpha.core.exception.BusinessException;
import com.alpha.kernel.domain.exception.KernelError;
import com.alpha.kernel.domain.model.ApplyOrder;
import com.alpha.kernel.domain.model.ProcessRule;
import com.alpha.kernel.domain.spi.ProcessStepHandler;

import java.util.Map;

/**
 * 流程编排领域服务：
 * 收口“智能定位上一个人工交互步骤”、“不可逆步骤校验”与“逆序补偿执行”等跨步骤领域不变量。
 */
public class ProcessOrchestrationDomainService {

  /**
   * 智能回退至最近的前置人工交互节点（自动跳过纯自动步骤如风控检查），并逆序触发中间步骤补偿。
   */
  public void rollbackToPreviousInteractiveStep(
      ApplyOrder order,
      ProcessRule rule,
      Map<String, ProcessStepHandler> handlers,
      String actorId,
      String reason) {
    int currentIndex = order.currentStepIndex();
    if (currentIndex <= 0) {
      throw new BusinessException(KernelError.INVALID_STATE_TRANSITION)
          .withUserDetail("当前已在第一步，无法继续回退");
    }

    int targetIndex = -1;
    for (int i = currentIndex - 1; i >= 0; i--) {
      String candidateCode = order.configuredSteps().get(i);
      ProcessStepHandler candidate = handlers.get(candidateCode);
      if (candidate != null && candidate.isInteractive()) {
        targetIndex = i;
        break;
      }
    }

    if (targetIndex < 0) {
      throw new BusinessException(KernelError.INVALID_STATE_TRANSITION)
          .withUserDetail("前置无人工交互节点可回退");
    }

    // 校验路径上的所有步骤均允许回退，并逆序触发补偿钩子
    for (int i = currentIndex; i >= targetIndex; i--) {
      String code = order.configuredSteps().get(i);
      ProcessStepHandler handler = handlers.get(code);
      if (handler != null) {
        if (!handler.supportsRollback()) {
          throw new BusinessException(KernelError.INVALID_STATE_TRANSITION)
              .withUserDetail("步骤 [" + code + "] 属于不可逆里程碑，不允许回退");
        }
        handler.onRollback(
            new ProcessStepHandler.StepContext(
                order, rule, actorId, ProcessStepHandler.TriggerMode.HUMAN_ADVANCE, Map.of()));
      }
    }

    order.rollbackToStepIndex(targetIndex, actorId, reason);
  }
}
