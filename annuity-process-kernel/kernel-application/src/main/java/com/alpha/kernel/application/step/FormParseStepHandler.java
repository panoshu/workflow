package com.alpha.kernel.application.step;

import com.alpha.kernel.domain.model.StepExecutionModels;
import com.alpha.kernel.domain.spi.ProcessStepHandler;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 内置步骤：表单上传与解析结果检查（stepCode = FORM_PARSE）。
 * - 若初始属性或异步解析事件报告存在表单校验错误 -> 挂起等待用户下载错误 Excel 修正后重传；
 * - 若已拿到 parsedDataFileId 且无错误 -> 自动推进下一步；
 * - 若尚未上传解析文件 -> 挂起等待异步解析事件（file.form.parsed.v1）或前端提交文件。
 */
@Component
public class FormParseStepHandler implements ProcessStepHandler {

  public static final String STEP_CODE = "FORM_PARSE";

  @Override
  public String stepCode() {
    return STEP_CODE;
  }

  @Override
  public StepOutcome execute(StepContext context) {
    // 如果是用户点击“上一步”退回至表单步骤，直接挂起展示当前已传文件信息，等待用户重新上传或确认推进
    if (context.triggerMode() == TriggerMode.ROLLBACK_LANDED) {
      String existingFileId = context.getAttribute("parsedDataFileId", String.class);
      StepExecutionModels.HumanActionSpec action =
          new StepExecutionModels.HumanActionSpec(
              "UPLOAD_OR_CONFIRM_FORM",
              "请核对或重新上传业务表单",
              "已退回至表单处理步骤，可重新上传 Excel 文件或直接确认进入下一步",
              List.of(),
              existingFileId,
              Map.of());
      return StepOutcome.suspendForHuman(action, Map.of());
    }

    Boolean hasErrors = resolveValue(context, "hasErrors", Boolean.class);
    String errorReportFileId = resolveValue(context, "errorReportFileId", String.class);
    Integer errorCount = resolveValue(context, "errorCount", Integer.class);
    String parsedDataFileId = resolveValue(context, "parsedDataFileId", String.class);

    if (Boolean.TRUE.equals(hasErrors)) {
      int count = errorCount != null ? errorCount : 1;
      StepExecutionModels.HumanActionSpec action =
          new StepExecutionModels.HumanActionSpec(
              "DOWNLOAD_AND_FIX_FORM_ERRORS",
              "表单数据校验不通过",
              "表单校验存在 " + count + " 行错误，请下载错误明细 Excel 修正后重新上传",
              List.of("存在 " + count + " 条数据格式或必填项错误"),
              errorReportFileId,
              Map.of("errorCount", count));
      return StepOutcome.suspendForHuman(
          action,
          Map.of(
              "hasErrors", true,
              "errorReportFileId", errorReportFileId != null ? errorReportFileId : ""));
    }

    if (parsedDataFileId != null && !parsedDataFileId.isBlank()) {
      return StepOutcome.proceed(
          Map.of(
              "parsedDataFileId", parsedDataFileId,
              "hasErrors", false));
    }

    return StepOutcome.suspendForAsync("file.form.parsed.v1", Map.of());
  }

  private <T> T resolveValue(StepContext ctx, String key, Class<T> type) {
    T fromInput = ctx.getInput(key, type);
    return fromInput != null ? fromInput : ctx.getAttribute(key, type);
  }
}
