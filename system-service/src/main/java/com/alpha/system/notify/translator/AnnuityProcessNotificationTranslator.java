package com.alpha.system.notify.translator;

import com.alpha.system.api.NotificationChannel;
import com.alpha.system.api.SystemDtos;
import com.alpha.system.notify.spi.NotificationEventTranslator;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/**
 * 年金业务流程领域事件多渠道通知翻译器：
 * 审批退回与正式受理同时触达站内信 + 短信；表单解析失败发送站内信提醒。
 */
@Component
public class AnnuityProcessNotificationTranslator implements NotificationEventTranslator {

  @Override
  public boolean supports(String eventType) {
    return eventType != null
        && (eventType.contains("ApprovalRejected")
        || eventType.contains("ApplyAccepted")
        || eventType.contains("FormParseFailed"));
  }

  @Override
  public Optional<SystemDtos.SendNotificationRequest> translate(String eventType, JsonNode payload) {
    String recipient = payload.path("operatorId").asText("u-op-1");
    String mobile = payload.path("mobile").asText("13800138000");
    String applyId = payload.path("applyId").asText("");
    String planCode = payload.path("planCode").asText("");

    if (eventType.contains("ApprovalRejected")) {
      String reason = payload.path("reason").asText("审批退回，请核对材料后重新提交");
      return Optional.of(new SystemDtos.SendNotificationRequest(
          recipient, mobile, "INTERNET",
          Set.of(NotificationChannel.SITE_MESSAGE, NotificationChannel.SMS),
          "WORKFLOW",
          "业务申请被退回（" + applyId + "）",
          "计划 " + planCode + " 的受理单 " + applyId + " 审批未通过：" + reason,
          applyId));
    }
    if (eventType.contains("ApplyAccepted")) {
      return Optional.of(new SystemDtos.SendNotificationRequest(
          recipient, mobile, "INTERNET",
          Set.of(NotificationChannel.SITE_MESSAGE, NotificationChannel.SMS),
          "WORKFLOW",
          "业务已正式受理（" + applyId + "）",
          "计划 " + planCode + " 的受理单 " + applyId + " 已受理成功。",
          applyId));
    }
    return Optional.of(new SystemDtos.SendNotificationRequest(
        recipient, mobile, "INTERNET",
        Set.of(NotificationChannel.SITE_MESSAGE),
        "WORKFLOW",
        "表单校验异常提醒",
        "批次/受理单 " + applyId + " 表单解析存在错误，请下载错误报告修正后重传。",
        applyId));
  }
}
