package com.alpha.external.application.dto;

import java.util.List;

/**
 * 外部主数据/CRM 返回的原始机构记录（可能仅包含 parentOrgId 邻接关系，或包含 materializedPath 物化路径）。
 */
public record ExternalOrgRecord(
    String orgId,
    String orgName,
    String parentOrgId,
    Integer explicitLevel,
    String materializedPath,
    List<String> boundPlanCodes,
    boolean hq) {
}
