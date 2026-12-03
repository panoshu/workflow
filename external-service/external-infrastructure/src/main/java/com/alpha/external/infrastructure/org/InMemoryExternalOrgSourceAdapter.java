package com.alpha.external.infrastructure.org;

import com.alpha.external.application.dto.ExternalOrgRecord;
import com.alpha.external.application.port.ExternalOrgSourcePort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 外部客户/机构主数据默认数据源适配器（演示/开发兜底）。
 * <p>模拟包含总公司、省分/二级集团、下属平行子公司及总部节点的树形组织结构；
 * 生产环境只需提供连接真实 CRM/客户主数据系统的 {@link ExternalOrgSourcePort} 实现即可替换。
 */
@Component
@ConditionalOnMissingBean(ExternalOrgSourcePort.class)
public class InMemoryExternalOrgSourceAdapter implements ExternalOrgSourcePort {

  private static final List<ExternalOrgRecord> DEMO_ORG_TREE = List.of(
      new ExternalOrgRecord(
          "ORG-HQ",
          "总部受托管理中心",
          null,
          1,
          "/ORG-HQ",
          List.of("PLAN-HQ-001"),
          true),
      new ExternalOrgRecord(
          "CUST-DEMO-GROUP",
          "示范控股集团（一级母机构）",
          "ORG-HQ",
          2,
          "/ORG-HQ/CUST-DEMO-GROUP",
          List.of("PLAN-GROUP-MAIN"),
          false),
      new ExternalOrgRecord(
          "CUST-DEMO-BR-NORTH",
          "示范控股北方分公司（二级父机构）",
          "CUST-DEMO-GROUP",
          3,
          "/ORG-HQ/CUST-DEMO-GROUP/CUST-DEMO-BR-NORTH",
          List.of("PLAN-BR-NORTH-01"),
          false),
      new ExternalOrgRecord(
          "CUST-DEMO-001",
          "示范控股北京子公司（三级经办机构）",
          "CUST-DEMO-BR-NORTH",
          4,
          "/ORG-HQ/CUST-DEMO-GROUP/CUST-DEMO-BR-NORTH/CUST-DEMO-001",
          List.of("PLAN-DEMO-001", "PLAN-DEMO-002"),
          false),
      new ExternalOrgRecord(
          "CUST-DEMO-002",
          "示范控股天津子公司（同级平行兄弟机构）",
          "CUST-DEMO-BR-NORTH",
          4,
          "/ORG-HQ/CUST-DEMO-GROUP/CUST-DEMO-BR-NORTH/CUST-DEMO-002",
          List.of("PLAN-DEMO-003"),
          false),
      new ExternalOrgRecord(
          "CUST-DEMO-003",
          "示范控股河北子公司（同级平行兄弟机构）",
          "CUST-DEMO-BR-NORTH",
          4,
          "/ORG-HQ/CUST-DEMO-GROUP/CUST-DEMO-BR-NORTH/CUST-DEMO-003",
          List.of("PLAN-DEMO-004"),
          false));

  @Override
  public List<ExternalOrgRecord> fetchAllOrgRecords() {
    return DEMO_ORG_TREE;
  }
}
