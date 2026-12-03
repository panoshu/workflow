package com.alpha.external.api.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 外部邮件发送请求契约。
 */
public record EmailSendDTO(
    @NotBlank(message = "收件邮箱不能为空") String email,
    @NotBlank(message = "邮件主题不能为空") String subject,
    @NotBlank(message = "邮件正文不能为空") String content,
    String bizRefId) {
}
