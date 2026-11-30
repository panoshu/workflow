package com.alpha.kernel.application.step;

import com.alpha.kernel.domain.model.ApplyOrder;
import com.alpha.kernel.domain.port.KernelPorts;
import com.alpha.kernel.domain.spi.ProcessStepHandler;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 内置步骤：提交外部核心系统受理并生成 PDF 受理回执单（stepCode = SUBMIT_EXTERNAL）。
 * 一旦提交外部系统受理即成为不可逆里程碑（supportsRollback = false）。
 */
@Component
public class ExternalSubmitStepHandler implements ProcessStepHandler {

  public static final String STEP_CODE = "SUBMIT_EXTERNAL";
  public static final String EVENT_EXTERNAL_COMPLETED = "annuity.external.completed.v1";

  private final KernelPorts.ExternalBusinessPort externalPort;
  private final KernelPorts.ReceiptDocumentPort receiptPort;

  public ExternalSubmitStepHandler(
      KernelPorts.ExternalBusinessPort externalPort,
      KernelPorts.ReceiptDocumentPort receiptPort) {
    this.externalPort = externalPort;
    this.receiptPort = receiptPort;
  }

  @Override
  public String stepCode() {
    return STEP_CODE;
  }

  @Override
  public boolean supportsRollback() {
    return false;
  }

  @Override
  public StepOutcome execute(StepContext context) {
    if (context.triggerMode() == TriggerMode.ASYNC_RESUME) {
      String externalResult =
          String.valueOf(context.inputs().getOrDefault("externalResult", "SUCCESS"));
      return StepOutcome.proceed(Map.of("externalResult", externalResult));
    }

    ApplyOrder order = context.order();
    String acceptanceNo = externalPort.submitToExternal(order);
    order.assignAcceptanceNo(acceptanceNo);

    String receiptTemplate =
        context.rule().receiptTemplateCode() != null
            ? context.rule().receiptTemplateCode()
            : "enterprise-annuity-enroll-template";
    String receiptFileId =
        receiptPort.generateAcceptanceReceipt(
            order, acceptanceNo, receiptTemplate, context.actorId());

    return StepOutcome.suspendForAsync(
        EVENT_EXTERNAL_COMPLETED,
        Map.of("receiptFileId", receiptFileId));
  }
}
