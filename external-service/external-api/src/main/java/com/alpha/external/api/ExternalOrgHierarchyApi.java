package com.alpha.external.api;

import com.alpha.core.web.api.ApiResult;
import com.alpha.external.api.dto.OrgNodeDTO;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.util.List;

/**
 * 外部客户/机构层级查询统一契约：
 * 由 external-service 屏蔽外部机构主数据接口协议与层级计算规则变化，向内部服务提供稳定语义查询接口。
 */
@HttpExchange("/api/v1/external/org-hierarchy")
public interface ExternalOrgHierarchyApi {

  /**
   * 查询指定机构节点详情（含所属层级、父机构、物化路径及关联计划编码）。
   */
  @GetExchange("/node")
  ApiResult<OrgNodeDTO> getOrgNode(@RequestParam("orgId") String orgId);

  /**
   * 查询指定机构的同级平行兄弟机构（同一直接父机构下，排除本机构自身）。
   */
  @GetExchange("/siblings")
  ApiResult<List<OrgNodeDTO>> listDirectSiblings(@RequestParam("orgId") String orgId);

  /**
   * 查询指定机构的上级祖先机构列表（按从近到远顺序：直接父机构 -> 祖父机构 -> ... -> 根机构）。
   */
  @GetExchange("/ancestors")
  ApiResult<List<OrgNodeDTO>> listAncestors(@RequestParam("orgId") String orgId);

  /**
   * 查询全量机构层级节点列表（用于管理端配置或层级预览）。
   */
  @GetExchange("/tree")
  ApiResult<List<OrgNodeDTO>> listAllNodes();
}
