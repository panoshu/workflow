package com.alpha.external.application.service;

import com.alpha.external.application.port.ExternalEmailPort;
import com.alpha.external.application.port.ExternalSmsPort;
import org.springframework.stereotype.Service;

/**
 * 外部通知网关应用服务（统一收口外部短信与邮件调度，隔离内部服务对供应商协议的感知）。
 */
@Service
public class ExternalNotificationService {

  private final ExternalSmsPort smsPort;
  private final ExternalEmailPort emailPort;

  public ExternalNotificationService(ExternalSmsPort smsPort, ExternalEmailPort emailPort) {
    this.smsPort = smsPort;
    this.emailPort = emailPort;
  }

  public ExternalSmsPort.Receipt sendSms(String mobile, String content, String bizRefId) {
    return smsPort.sendSms(mobile, content, bizRefId);
  }

  public ExternalEmailPort.Receipt sendEmail(
      String email, String subject, String content, String bizRefId) {
    return emailPort.sendEmail(email, subject, content, bizRefId);
  }
}
