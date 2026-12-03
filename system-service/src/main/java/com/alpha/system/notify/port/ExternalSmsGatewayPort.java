package com.alpha.system.notify.port;

/**
 * 外部短信发送端口（隔离具体外部短信 API 协议与供应商差异，主流程不感知实现细节）。
 */
public interface ExternalSmsGatewayPort {

  /**
   * 发送短信。
   *
   * @param mobile   目标手机号
   * @param content  短信正文
   * @param bizRefId 业务关联号
   * @return 外部网关回执流水号
   */
  String sendSms(String mobile, String content, String bizRefId);
}
