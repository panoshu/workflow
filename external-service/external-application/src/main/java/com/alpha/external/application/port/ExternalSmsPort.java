package com.alpha.external.application.port;

/**
 * 外部短信供应商调用端口（由 external-infrastructure 实现具体供应商对接或挡板）。
 */
public interface ExternalSmsPort {
  Receipt sendSms(String mobile, String content, String bizRefId);

  record Receipt(String receiptId, String provider, boolean mockMode) {
  }
}
