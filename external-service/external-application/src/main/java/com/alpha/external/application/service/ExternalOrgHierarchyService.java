package com.alpha.external.application.service;

import com.alpha.external.application.dto.ExternalOrgRecord;
import com.alpha.external.application.port.ExternalOrgSourcePort;
import com.alpha.external.application.strategy.AdjacencyTreeOrgCalculator;
import com.alpha.external.application.strategy.OrgHierarchyCalculator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 外部机构层级查询应用服务：
 * <p>通过可插拔 {@link OrgHierarchyCalculator} 策略（由 {@code alpha.external.org.hierarchy-strategy} 控制），
 * 屏蔽外部主数据接口字段和层级计算口径变化，向内部服务提供稳定的层级查询能力。
 */
@Service
public class ExternalOrgHierarchyService {

  private final ExternalOrgSourcePort orgSourcePort;
  private final Map<String, OrgHierarchyCalculator> calculators;
  private final String activeStrategyCode;

  public ExternalOrgHierarchyService(
      ExternalOrgSourcePort orgSourcePort,
      List<OrgHierarchyCalculator> calculatorList,
      @Value("${alpha.external.org.hierarchy-strategy:" + AdjacencyTreeOrgCalculator.CODE + "}")
      String activeStrategyCode) {
    this.orgSourcePort = orgSourcePort;
    this.activeStrategyCode = activeStrategyCode;
    this.calculators = new LinkedHashMap<>();
    for (OrgHierarchyCalculator calculator : calculatorList) {
      this.calculators.put(calculator.strategyCode(), calculator);
    }
  }

  public Optional<ResolvedOrgNode> getOrgNode(String orgId) {
    Map<String, ExternalOrgRecord> byId = loadIndex();
    ExternalOrgRecord record = byId.get(orgId);
    if (record == null) {
      return Optional.empty();
    }
    return Optional.of(toResolved(record, byId));
  }

  public List<ResolvedOrgNode> listDirectSiblings(String orgId) {
    Map<String, ExternalOrgRecord> byId = loadIndex();
    return activeCalculator().resolveDirectSiblings(orgId, byId).stream()
        .map(r -> toResolved(r, byId))
        .toList();
  }

  public List<ResolvedOrgNode> listAncestors(String orgId) {
    Map<String, ExternalOrgRecord> byId = loadIndex();
    return activeCalculator().resolveAncestors(orgId, byId).stream()
        .map(r -> toResolved(r, byId))
        .toList();
  }

  public List<ResolvedOrgNode> listAllNodes() {
    Map<String, ExternalOrgRecord> byId = loadIndex();
    return byId.values().stream().map(r -> toResolved(r, byId)).toList();
  }

  private ResolvedOrgNode toResolved(ExternalOrgRecord record, Map<String, ExternalOrgRecord> byId) {
    OrgHierarchyCalculator calculator = activeCalculator();
    String parentId = calculator.resolveParentOrgId(record.orgId(), byId).orElse(record.parentOrgId());
    int level = calculator.resolveLevel(record.orgId(), byId);
    return new ResolvedOrgNode(
        record.orgId(),
        record.orgName(),
        parentId,
        level,
        record.materializedPath(),
        record.boundPlanCodes() == null ? List.of() : record.boundPlanCodes(),
        record.hq());
  }

  private Map<String, ExternalOrgRecord> loadIndex() {
    Map<String, ExternalOrgRecord> byId = new LinkedHashMap<>();
    for (ExternalOrgRecord record : orgSourcePort.fetchAllOrgRecords()) {
      byId.put(record.orgId(), record);
    }
    return byId;
  }

  private OrgHierarchyCalculator activeCalculator() {
    OrgHierarchyCalculator calc = calculators.get(activeStrategyCode);
    if (calc == null) {
      throw new IllegalStateException("未找到配置的机构层级计算策略: " + activeStrategyCode);
    }
    return calc;
  }

  public record ResolvedOrgNode(
      String orgId,
      String orgName,
      String parentOrgId,
      int level,
      String materializedPath,
      List<String> boundPlanCodes,
      boolean hq) {
  }
}
