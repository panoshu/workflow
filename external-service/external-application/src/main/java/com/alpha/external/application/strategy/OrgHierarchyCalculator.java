package com.alpha.external.application.strategy;

import com.alpha.external.application.dto.ExternalOrgRecord;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 机构层级关系计算策略 SPI：
 * <p>当外部系统的机构层级存储方式或计算口径变化（如从邻接表 parentOrgId 切换为物化路径 materializedPath，
 * 或按特定业务口径裁剪层级）时，只需新增或切换本策略实现，内部流程引擎完全零感知、零修改。
 */
public interface OrgHierarchyCalculator {

  /**
   * 策略标识（如 ADJACENCY、MATERIALIZED_PATH），通过配置项切换
   */
  String strategyCode();

  /**
   * 计算指定机构的直接父机构 ID
   */
  Optional<String> resolveParentOrgId(String orgId, Map<String, ExternalOrgRecord> byId);

  /**
   * 计算指定机构的直属同级平行兄弟机构（同一直接父机构下，排除自身）
   */
  List<ExternalOrgRecord> resolveDirectSiblings(String orgId, Map<String, ExternalOrgRecord> byId);

  /**
   * 计算指定机构的上级祖先机构列表（从近到远：直接父机构 -> 祖父机构 -> ... -> 根机构）
   */
  List<ExternalOrgRecord> resolveAncestors(String orgId, Map<String, ExternalOrgRecord> byId);

  /**
   * 计算指定机构所处的绝对层级（根机构为 1，直属子机构为 2，以此类推）
   */
  int resolveLevel(String orgId, Map<String, ExternalOrgRecord> byId);
}
