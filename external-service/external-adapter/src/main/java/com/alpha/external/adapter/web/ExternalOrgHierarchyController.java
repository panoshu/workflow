package com.alpha.external.adapter.web;

import com.alpha.core.web.api.ApiResult;
import com.alpha.external.api.ExternalOrgHierarchyApi;
import com.alpha.external.api.dto.OrgNodeDTO;
import com.alpha.external.application.service.ExternalOrgHierarchyService;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 外部客户/机构层级查询统一控制器。
 */
@RestController
public class ExternalOrgHierarchyController implements ExternalOrgHierarchyApi {

  private final ExternalOrgHierarchyService orgHierarchyService;

  public ExternalOrgHierarchyController(ExternalOrgHierarchyService orgHierarchyService) {
    this.orgHierarchyService = orgHierarchyService;
  }

  @Override
  public ApiResult<OrgNodeDTO> getOrgNode(String orgId) {
    return ApiResult.success(
        orgHierarchyService.getOrgNode(orgId).map(this::toDto).orElse(null));
  }

  @Override
  public ApiResult<List<OrgNodeDTO>> listDirectSiblings(String orgId) {
    return ApiResult.success(
        orgHierarchyService.listDirectSiblings(orgId).stream().map(this::toDto).toList());
  }

  @Override
  public ApiResult<List<OrgNodeDTO>> listAncestors(String orgId) {
    return ApiResult.success(
        orgHierarchyService.listAncestors(orgId).stream().map(this::toDto).toList());
  }

  @Override
  public ApiResult<List<OrgNodeDTO>> listAllNodes() {
    return ApiResult.success(
        orgHierarchyService.listAllNodes().stream().map(this::toDto).toList());
  }

  private OrgNodeDTO toDto(ExternalOrgHierarchyService.ResolvedOrgNode node) {
    return new OrgNodeDTO(
        node.orgId(),
        node.orgName(),
        node.parentOrgId(),
        node.level(),
        node.materializedPath(),
        node.boundPlanCodes(),
        node.hq());
  }
}
