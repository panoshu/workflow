package com.alpha.kernel.domain.service;

import com.alpha.core.exception.DomainException;
import com.alpha.kernel.domain.exception.KernelError;
import com.alpha.kernel.domain.model.ApplyOrder;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.ProcessRule;
import java.util.List;

/**
 * 申请单流程流转领域服务：收口依赖差异化策略（ProcessRule）的状态推进与回退不变量。
 */
public class ApplyFlowPolicy {

  /**
   * 外部校验或提示确认完成后，若当前差异化配置未包含材料收集步骤（MATERIAL_COLLECT），则自动跳过材料绑定。
   */
  public void autoSkipMaterialsIfUnconfigured(
      ApplyOrder order, ProcessRule rule, String actorId) {
    if (order.status() == KernelEnums.ApplyStatus.MATERIALS_PENDING
        && !rule.hasStep("MATERIAL_COLLECT")) {
      order.bindMaterials(List.of(), actorId);
    }
  }

  /**
   * 根据当前申请单状态与流程配置，执行合法的退回上一步操作。
   */
  public void rollbackToPreviousStep(
      ApplyOrder order, ProcessRule rule, String actorId, String reason) {
    KernelEnums.ApplyStatus target =
        switch (order.status()) {
          case READY_TO_SUBMIT ->
              rule.hasStep("MATERIAL_COLLECT")
                  ? KernelEnums.ApplyStatus.MATERIALS_PENDING
                  : KernelEnums.ApplyStatus.DRAFT;
          case MATERIALS_PENDING, CONFIRM_REQUIRED, BLOCKED_FIX_REQUIRED ->
              KernelEnums.ApplyStatus.DRAFT;
          default -> throw new DomainException(KernelError.INVALID_STATE_TRANSITION);
        };
    order.rollbackTo(target, target.name(), actorId, reason);
  }
}
