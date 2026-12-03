package com.alpha.external.api.dto;

/**
 * 个人 UKEY 验签响应
 */
public record PersonalUkeyVerifyRespDTO(boolean valid, String serialNo) {
}
