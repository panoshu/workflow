package com.alpha.external.application.strategy;

import com.alpha.external.application.dto.ExternalOrgRecord;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * 基于“物化路径（materializedPath，如 /ROOT/GROUP/SUB）”的机构层级计算策略。
 * <p>当外部主数据系统改用物化路径或前缀编码表达层级时，切换本策略即可生效，无需修改审批引擎。
 */
@Component
public class MaterializedPathOrgCalculator implements OrgHierarchyCalculator {

  public static final String CODE = "MATERIALIZED_PATH";

  @Override
  public String strategyCode() {
    return CODE;
  }

  @Override
  public Optional<String> resolveParentOrgId(String orgId, Map<String, ExternalOrgRecord> byId) {
    List<String> segments = pathSegments(byId.get(orgId));
    if (segments.size() >= 2) {
      return Optional.of(segments.get(segments.size() - 2));
    }
    ExternalOrgRecord node = byId.get(orgId);
    if (node != null && node.parentOrgId() != null && !node.parentOrgId().isBlank()) {
      return Optional.of(node.parentOrgId());
    }
    return Optional.empty();
  }

  @Override
  public List<ExternalOrgRecord> resolveDirectSiblings(
      String orgId, Map<String, ExternalOrgRecord> byId) {
    ExternalOrgRecord self = byId.get(orgId);
    if (self == null) {
      return List.of();
    }
    Optional<String> parentOpt = resolveParentOrgId(orgId, byId);
    if (parentOpt.isEmpty()) {
      return List.of();
    }
    String parentId = parentOpt.get();
    return byId.values().stream()
        .filter(r -> !Objects.equals(orgId, r.orgId()))
        .filter(r -> Objects.equals(parentId, resolveParentOrgId(r.orgId(), byId).orElse(null)))
        .toList();
  }

  @Override
  public List<ExternalOrgRecord> resolveAncestors(
      String orgId, Map<String, ExternalOrgRecord> byId) {
    List<String> segments = pathSegments(byId.get(orgId));
    if (segments.size() <= 1) {
      return List.of();
    }
    // 路径从根到自身，祖先需按“从近到远（直接父机构 -> ... -> 根机构）”逆序返回
    List<String> ancestorIds = new ArrayList<>(segments.subList(0, segments.size() - 1));
    Collections.reverse(ancestorIds);
    List<ExternalOrgRecord> ancestors = new ArrayList<>();
    for (String aid : ancestorIds) {
      ExternalOrgRecord record = byId.get(aid);
      if (record != null) {
        ancestors.add(record);
      }
    }
    return ancestors;
  }

  @Override
  public int resolveLevel(String orgId, Map<String, ExternalOrgRecord> byId) {
    List<String> segments = pathSegments(byId.get(orgId));
    if (!segments.isEmpty()) {
      return segments.size();
    }
    ExternalOrgRecord node = byId.get(orgId);
    return node == null ? 0 : (node.explicitLevel() != null ? node.explicitLevel() : 1);
  }

  private List<String> pathSegments(ExternalOrgRecord record) {
    if (record == null || record.materializedPath() == null || record.materializedPath().isBlank()) {
      return List.of();
    }
    return Arrays.stream(record.materializedPath().split("/"))
        .filter(s -> s != null && !s.isBlank())
        .toList();
  }
}
