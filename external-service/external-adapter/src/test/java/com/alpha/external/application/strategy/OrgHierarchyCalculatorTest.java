package com.alpha.external.application.strategy;

import com.alpha.external.application.dto.ExternalOrgRecord;
import com.alpha.external.application.service.ExternalOrgHierarchyService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OrgHierarchyCalculatorTest {

  private static final List<ExternalOrgRecord> TREE = List.of(
      new ExternalOrgRecord("ORG-HQ", "总部", null, 1, "/ORG-HQ", List.of("P-HQ"), true),
      new ExternalOrgRecord("ORG-GRP", "集团", "ORG-HQ", 2, "/ORG-HQ/ORG-GRP", List.of("P-GRP"), false),
      new ExternalOrgRecord("ORG-BR", "分公司", "ORG-GRP", 3, "/ORG-HQ/ORG-GRP/ORG-BR", List.of("P-BR"), false),
      new ExternalOrgRecord("ORG-SUB1", "子公司1", "ORG-BR", 4, "/ORG-HQ/ORG-GRP/ORG-BR/ORG-SUB1", List.of("P-1"), false),
      new ExternalOrgRecord("ORG-SUB2", "子公司2", "ORG-BR", 4, "/ORG-HQ/ORG-GRP/ORG-BR/ORG-SUB2", List.of("P-2"), false),
      new ExternalOrgRecord("ORG-OTHER-SUB", "他省子公司", "ORG-GRP", 3, "/ORG-HQ/ORG-GRP/ORG-OTHER-SUB", List.of("P-3"), false));

  @Test
  void adjacencyStrategyShouldResolveSiblingsAndAncestorsExcludingSelf() {
    ExternalOrgHierarchyService service = new ExternalOrgHierarchyService(
        () -> TREE,
        List.of(new AdjacencyTreeOrgCalculator(), new MaterializedPathOrgCalculator()),
        AdjacencyTreeOrgCalculator.CODE);

    List<ExternalOrgHierarchyService.ResolvedOrgNode> siblings = service.listDirectSiblings("ORG-SUB1");
    assertThat(siblings)
        .extracting(ExternalOrgHierarchyService.ResolvedOrgNode::orgId)
        .containsExactly("ORG-SUB2");

    List<ExternalOrgHierarchyService.ResolvedOrgNode> ancestors = service.listAncestors("ORG-SUB1");
    assertThat(ancestors)
        .extracting(ExternalOrgHierarchyService.ResolvedOrgNode::orgId)
        .containsExactly("ORG-BR", "ORG-GRP", "ORG-HQ");
  }

  @Test
  void materializedPathStrategyShouldProduceConsistentHierarchyWhenExternalStructureSwitches() {
    ExternalOrgHierarchyService service = new ExternalOrgHierarchyService(
        () -> TREE,
        List.of(new AdjacencyTreeOrgCalculator(), new MaterializedPathOrgCalculator()),
        MaterializedPathOrgCalculator.CODE);

    assertThat(service.listDirectSiblings("ORG-SUB1"))
        .extracting(ExternalOrgHierarchyService.ResolvedOrgNode::orgId)
        .containsExactly("ORG-SUB2");

    assertThat(service.listAncestors("ORG-SUB1"))
        .extracting(ExternalOrgHierarchyService.ResolvedOrgNode::orgId)
        .containsExactly("ORG-BR", "ORG-GRP", "ORG-HQ");

    assertThat(service.getOrgNode("ORG-SUB1")).get()
        .extracting(ExternalOrgHierarchyService.ResolvedOrgNode::level)
        .isEqualTo(4);
  }
}
