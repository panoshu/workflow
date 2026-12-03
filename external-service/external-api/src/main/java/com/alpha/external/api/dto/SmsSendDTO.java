package com.alpha.external.api.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 外部短信发送请求契约。
 */
public record SmsSendDTO(
    @NotBlank(message = "手机号不能为空") String mobile,
    @NotBlank(message = "短信内容不能为空") String content,
    String bizRefId) {
}
