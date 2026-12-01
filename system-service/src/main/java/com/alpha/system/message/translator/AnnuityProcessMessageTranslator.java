package com.alpha.system.message.translator;

import com.alpha.system.message.spi.SiteMessageEventTranslator;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 年金业务流程事件翻译器：将审批退回、受理完成等事件转化为经办人站内信。
 */
@Component
public class AnnuityProcessMessageTranslator implements SiteMessageEventTranslator {

  @Override
  public boolean supports(String eventType) {
    return eventType != null
        && (eventType.contains("ApprovalRejected")
            || eventType.contains("ApplyAccepted")
            || eventType.contains("FormParseFailed"));
  }

  @Override
  public Optional<SiteMessageDraft> translate(String eventType, JsonNode payload) {
    String recipient = payload.path("operatorId").asText("u-op-1");
    String applyId = payload.path("applyId").asText("");
    String planCode = payload.path("planCode").asText("");
    if (eventType.contains("ApprovalRejected")) {
      String reason = payload.path("reason").asText("审批退回，请核对材料后重新提交");
      return Optional.of(new SiteMessageDraft(
          recipient, "INTERNET", "WORKFLOW",
          "业务申请被退回（" + applyId + "）",
          "计划 " + planCode + " 的受理单 " + applyId + " 审批未通过：" + reason,
          applyId));
    }
    if (eventType.contains("ApplyAccepted")) {
      return Optional.of(new SiteMessageDraft(
          recipient, "INTERNET", "WORKFLOW",
          "业务已正式受理（" + applyId + "）",
          "计划 " + planCode + " 的受理单 " + applyId + " 已受理成功。",
          applyId));
    }
    return Optional.of(new SiteMessageDraft(
        recipient, "INTERNET", "WORKFLOW",
        "表单校验异常提醒",
        "批次/受理单 " + applyId + " 表单解析存在错误，请下载错误报告修正后重传。",
        applyId));
  }
}
