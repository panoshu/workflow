package com.alpha.external.application.strategy;

import com.alpha.external.application.dto.ExternalOrgRecord;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * 基于“邻接表（parentOrgId）”的机构层级计算策略。
 * <p>内置环路检测与最大深度保护，防止外部脏数据导致死循环。
 */
@Component
public class AdjacencyTreeOrgCalculator implements OrgHierarchyCalculator {

  public static final String CODE = "ADJACENCY";
  private static final int MAX_DEPTH = 32;

  @Override
  public String strategyCode() {
    return CODE;
  }

  @Override
  public Optional<String> resolveParentOrgId(String orgId, Map<String, ExternalOrgRecord> byId) {
    ExternalOrgRecord node = byId.get(orgId);
    if (node == null || node.parentOrgId() == null || node.parentOrgId().isBlank()) {
      return Optional.empty();
    }
    return Optional.of(node.parentOrgId());
  }

  @Override
  public List<ExternalOrgRecord> resolveDirectSiblings(
      String orgId, Map<String, ExternalOrgRecord> byId) {
    Optional<String> parentOpt = resolveParentOrgId(orgId, byId);
    if (parentOpt.isEmpty()) {
      // 顶级根机构无直接父机构；若存在同为根机构的兄弟节点，此处默认仅统计有共同直接父机构的平行兄弟机构
      return List.of();
    }
    String parentId = parentOpt.get();
    return byId.values().stream()
        .filter(r -> Objects.equals(parentId, r.parentOrgId()))
        .filter(r -> !Objects.equals(orgId, r.orgId()))
        .toList();
  }

  @Override
  public List<ExternalOrgRecord> resolveAncestors(
      String orgId, Map<String, ExternalOrgRecord> byId) {
    List<ExternalOrgRecord> ancestors = new ArrayList<>();
    Set<String> visited = new HashSet<>();
    visited.add(orgId);

    Optional<String> currentParent = resolveParentOrgId(orgId, byId);
    int hop = 0;
    while (currentParent.isPresent() && hop < MAX_DEPTH) {
      String pid = currentParent.get();
      if (!visited.add(pid)) {
        break;
      }
      ExternalOrgRecord parent = byId.get(pid);
      if (parent == null) {
        break;
      }
      ancestors.add(parent);
      currentParent = resolveParentOrgId(pid, byId);
      hop++;
    }
    return ancestors;
  }

  @Override
  public int resolveLevel(String orgId, Map<String, ExternalOrgRecord> byId) {
    ExternalOrgRecord node = byId.get(orgId);
    if (node == null) {
      return 0;
    }
    if (node.explicitLevel() != null && node.explicitLevel() > 0) {
      return node.explicitLevel();
    }
    return resolveAncestors(orgId, byId).size() + 1;
  }
}
