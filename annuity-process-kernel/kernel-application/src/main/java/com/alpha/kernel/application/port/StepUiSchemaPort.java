package com.alpha.kernel.application.port;

import java.util.Map;

/**
 * 步骤动态展示字段与提示文案解析端口（支持按 6 维业务要素 + 步骤编码增量合并并渲染动态占位符）。
 */
public interface StepUiSchemaPort {

  Map<String, Object> resolveUiSchema(
      String bizType,
      String stepCode,
      String customerCode,
      String productCode,
      String planCode,
      String operationMode,
      String accountManagerCode,
      Map<String, Object> baseUiSchema);
}
