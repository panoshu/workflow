package com.alpha.kernel.application.step;

import com.alpha.kernel.domain.model.StepExecutionModels;
import com.alpha.kernel.domain.port.KernelPorts;
import com.alpha.kernel.domain.spi.ProcessStepHandler;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 内置步骤：证明材料清单查询与上传绑定（stepCode = MATERIAL_COLLECT）。
 * 若 YAML 配置未包含此步骤编码，引擎会自动跳过；若包含此步骤，自动拉取所需材料清单并挂起等待上传。
 */
@Component
public class MaterialCollectStepHandler implements ProcessStepHandler {

  public static final String STEP_CODE = "MATERIAL_COLLECT";

  private final KernelPorts.ExternalBusinessPort externalPort;

  public MaterialCollectStepHandler(KernelPorts.ExternalBusinessPort externalPort) {
    this.externalPort = externalPort;
  }

  @Override
  public String stepCode() {
    return STEP_CODE;
  }

  @Override
  @SuppressWarnings("unchecked")
  public StepOutcome execute(StepContext context) {
    if (context.triggerMode() == TriggerMode.HUMAN_ADVANCE) {
      List<String> materialFileIds =
          (List<String>) context.inputs().getOrDefault("materialFileIds", List.of());
      return StepOutcome.proceed(Map.of("materialFileIds", List.copyOf(materialFileIds)));
    }

    List<String> requiredMaterials = externalPort.queryRequiredMaterials(context.order());
    StepExecutionModels.HumanActionSpec action =
        new StepExecutionModels.HumanActionSpec(
            "UPLOAD_MATERIALS",
            "请上传业务证明材料",
            "支持上传 PDF、图片或压缩包材料",
            requiredMaterials,
            null,
            Map.of("requiredMaterials", requiredMaterials));
    return StepOutcome.suspendForHuman(action, Map.of("requiredMaterials", requiredMaterials));
  }
}
