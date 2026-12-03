package com.alpha.external.api.dto;

import java.util.List;

/**
 * 外部机构（客户）层级节点标准契约。
 * <p>内部业务服务（如流程内核审批模块）仅消费此稳定契约，不感知外部 CRM/主数据系统的原始表结构或层级计算算法。
 */
public record OrgNodeDTO(
    String orgId,
    String orgName,
    String parentOrgId,
    int level,
    String materializedPath,
    List<String> boundPlanCodes,
    boolean hq) {
}
