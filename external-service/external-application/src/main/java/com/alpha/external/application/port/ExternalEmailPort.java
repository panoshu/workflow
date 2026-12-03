package com.alpha.external.application.port;

/**
 * 外部邮件供应商/SMTP 调用端口（由 external-infrastructure 实现具体供应商对接或挡板）。
 */
public interface ExternalEmailPort {
  Receipt sendEmail(String email, String subject, String content, String bizRefId);

  record Receipt(String receiptId, String provider, boolean mockMode) {
  }
}
