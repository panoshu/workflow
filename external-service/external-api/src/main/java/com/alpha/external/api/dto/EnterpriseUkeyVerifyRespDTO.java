package com.alpha.external.api.dto;

/**
 * 企业 UKEY 验签与客户号解析响应
 */
public record EnterpriseUkeyVerifyRespDTO(boolean valid, String customerCode, String serialNo) {
}
