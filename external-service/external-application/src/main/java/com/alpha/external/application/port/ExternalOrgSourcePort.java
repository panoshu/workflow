package com.alpha.external.application.port;

import com.alpha.external.application.dto.ExternalOrgRecord;

import java.util.List;
import java.util.Optional;

/**
 * 外部机构主数据拉取端口（隔离外部 CRM/客户主数据 HTTP/RPC 接口）。
 */
public interface ExternalOrgSourcePort {

  List<ExternalOrgRecord> fetchAllOrgRecords();

  default Optional<ExternalOrgRecord> fetchOrgRecord(String orgId) {
    return fetchAllOrgRecords().stream()
        .filter(r -> r.orgId().equals(orgId))
        .findFirst();
  }
}
