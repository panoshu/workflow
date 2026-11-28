package com.alpha.demo.service;

import com.alpha.external.api.dto.PortfolioItemDTO;

import java.util.List;

/**
 * 申请单创建及外部持仓余额查询结果（强类型 DTO，替代松散 Map）。
 */
public record ApplyCreationResult(
    String parentBatchId,
    String applyId,
    String portfolioCode,
    long totalItems,
    List<PortfolioItemDTO> items) {
}
