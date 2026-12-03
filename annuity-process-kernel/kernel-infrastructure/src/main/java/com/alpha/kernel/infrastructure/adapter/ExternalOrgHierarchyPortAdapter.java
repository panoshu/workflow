package com.alpha.kernel.infrastructure.adapter;

import com.alpha.core.web.api.ApiResult;
import com.alpha.external.api.ExternalOrgHierarchyApi;
import com.alpha.external.api.dto.OrgNodeDTO;
import com.alpha.kernel.domain.port.KernelPorts;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * 外部机构层级查询防腐适配器：
 * <p>严格遵循“所有外部接口调用收口于 external-service”的架构规范，
 * 通过 {@link ExternalOrgHierarchyApi}（@HttpExchange）调用 external-service 暴露的稳定接口。
 */
@Component
@ConditionalOnBean(ExternalOrgHierarchyApi.class)
public class ExternalOrgHierarchyPortAdapter implements KernelPorts.OrgHierarchyPort {

  private final ExternalOrgHierarchyApi orgHierarchyApi;

  public ExternalOrgHierarchyPortAdapter(ExternalOrgHierarchyApi orgHierarchyApi) {
    this.orgHierarchyApi = orgHierarchyApi;
  }

  @Override
  public Optional<OrgNode> findOrgNode(String orgId) {
    ApiResult<OrgNodeDTO> res = orgHierarchyApi.getOrgNode(orgId);
    if (res == null || !res.isSuccess() || res.data() == null) {
      return Optional.empty();
    }
    return Optional.of(toDomain(res.data()));
  }

  @Override
  public List<OrgNode> listDirectSiblings(String orgId) {
    ApiResult<List<OrgNodeDTO>> res = orgHierarchyApi.listDirectSiblings(orgId);
    if (res == null || !res.isSuccess() || res.data() == null) {
      return List.of();
    }
    return res.data().stream().map(this::toDomain).toList();
  }

  @Override
  public List<OrgNode> listAncestors(String orgId) {
    ApiResult<List<OrgNodeDTO>> res = orgHierarchyApi.listAncestors(orgId);
    if (res == null || !res.isSuccess() || res.data() == null) {
      return List.of();
    }
    return res.data().stream().map(this::toDomain).toList();
  }

  @Override
  public Optional<OrgNode> findHqOrg() {
    ApiResult<List<OrgNodeDTO>> res = orgHierarchyApi.listAllNodes();
    if (res == null || !res.isSuccess() || res.data() == null) {
      return Optional.empty();
    }
    return res.data().stream().filter(OrgNodeDTO::hq).map(this::toDomain).findFirst();
  }

  private OrgNode toDomain(OrgNodeDTO dto) {
    return new OrgNode(
        dto.orgId(),
        dto.orgName(),
        dto.parentOrgId(),
        dto.level(),
        dto.boundPlanCodes() == null ? List.of() : dto.boundPlanCodes(),
        dto.hq());
  }
}
