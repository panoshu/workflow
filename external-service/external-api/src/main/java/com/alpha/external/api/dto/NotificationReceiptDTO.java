package com.alpha.external.api.dto;

/**
 * 外部通知网关回执契约。
 */
public record NotificationReceiptDTO(
    String receiptId,
    String channel,
    String provider,
    boolean mockMode) {
}
