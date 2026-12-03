package com.alpha.system.notify.port;

/**
 * 外部邮件发送端口（隔离具体外部邮件 API 或 SMTP 实现，主流程不感知实现细节）。
 */
public interface ExternalEmailGatewayPort {

  /**
   * 发送邮件。
   *
   * @param email    目标邮箱
   * @param subject  邮件主题
   * @param content  邮件正文
   * @param bizRefId 业务关联号
   * @return 外部网关回执流水号
   */
  String sendEmail(String email, String subject, String content, String bizRefId);
}
