package com.alpha.external.api.dto;

/**
 * 个人 UKEY 验签请求
 */
public record PersonalUkeyVerifyReqDTO(String username, String signature) {
}
