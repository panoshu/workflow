package com.alpha.kernel.infrastructure.repository;

import com.alpha.kernel.domain.model.*;
import com.alpha.kernel.domain.port.KernelPorts;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcKernelRepositories implements
    KernelPorts.BusinessBatchRepository,
    KernelPorts.ApplyOrderRepository,
    KernelPorts.ApprovalInstanceRepository {

  private final JdbcClient jdbc;
  private final ObjectMapper objectMapper;

  public JdbcKernelRepositories(JdbcClient jdbc, ObjectMapper objectMapper) {
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
  }

  @Override
  public void save(BusinessBatch b) {
    jdbc.sql("""
            INSERT INTO annuity_business_batch
              (batch_id, biz_type, customer_code, product_code, plan_code, operation_mode,
               account_manager_code, operator_id, apply_ids_json, created_at)
            VALUES
              (:id, :bizType, :customerCode, :productCode, :planCode, :mode, :am, :op, :applyIds, :ts)
            ON DUPLICATE KEY UPDATE apply_ids_json = VALUES(apply_ids_json)
            """)
        .param("id", b.id().value())
        .param("bizType", b.bizType())
        .param("customerCode", b.customerCode())
        .param("productCode", b.productCode())
        .param("planCode", b.planCode())
        .param("mode", b.operationMode().name())
        .param("am", b.accountManagerCode())
        .param("op", b.operatorId())
        .param("applyIds", toJson(b.applyIds()))
        .param("ts", Timestamp.from(b.createdAt()))
        .update();
  }

  @Override
  public Optional<BusinessBatch> findById(KernelIds.BatchId id) {
    return jdbc.sql("SELECT * FROM annuity_business_batch WHERE batch_id = :id")
        .param("id", id.value())
        .query((rs, n) -> BusinessBatch.reconstitute(
            new KernelIds.BatchId(rs.getString("batch_id")),
            rs.getString("biz_type"),
            rs.getString("customer_code"),
            rs.getString("product_code"),
            rs.getString("plan_code"),
            KernelEnums.OperationMode.valueOf(rs.getString("operation_mode")),
            rs.getString("account_manager_code"),
            rs.getString("operator_id"),
            fromJson(rs.getString("apply_ids_json"), new TypeReference<>() {
            }),
            rs.getTimestamp("created_at").toInstant()))
        .optional();
  }

  @Override
  public void save(ApplyOrder o) {
    jdbc.sql("""
            INSERT INTO annuity_apply_order
              (apply_id, batch_id, biz_type, customer_code, product_code, plan_code, operation_mode,
               account_manager_code, operator_id, parsed_data_file_id, error_report_file_id, status, blockers_json, warnings_json,
               warnings_confirmed, materials_json, acceptance_no, receipt_file_id, reject_reason, created_at)
            VALUES
              (:id, :batchId, :bizType, :customerCode, :productCode, :planCode, :mode,
               :am, :op, :parsedId, :errId, :status, :blockers, :warnings, :confirmed, :materials, :accNo, :receiptId, :rej, :ts)
            ON DUPLICATE KEY UPDATE
              parsed_data_file_id = VALUES(parsed_data_file_id), error_report_file_id = VALUES(error_report_file_id), status = VALUES(status), blockers_json = VALUES(blockers_json), warnings_json = VALUES(warnings_json),
              warnings_confirmed = VALUES(warnings_confirmed), materials_json = VALUES(materials_json),
              acceptance_no = VALUES(acceptance_no), receipt_file_id = VALUES(receipt_file_id),
              reject_reason = VALUES(reject_reason)
            """)
        .param("id", o.id().value())
        .param("batchId", o.batchId())
        .param("bizType", o.bizType())
        .param("customerCode", o.customerCode())
        .param("productCode", o.productCode())
        .param("planCode", o.planCode())
        .param("mode", o.operationMode().name())
        .param("am", o.accountManagerCode())
        .param("op", o.operatorId())
        .param("parsedId", o.parsedDataFileId())
        .param("errId", o.errorReportFileId())
        .param("blockers", toJson(o.blockerMessages()))
        .param("status", o.status().name())
        .param("warnings", toJson(o.warningMessages()))
        .param("confirmed", o.warningsConfirmed())
        .param("materials", toJson(o.materialFileIds()))
        .param("accNo", o.acceptanceNo())
        .param("receiptId", o.receiptFileId())
        .param("rej", o.rejectReason())
        .param("ts", Timestamp.from(o.createdAt()))
        .update();
  }

  @Override
  public Optional<ApplyOrder> findById(KernelIds.ApplyId id) {
    return jdbc.sql("SELECT * FROM annuity_apply_order WHERE apply_id = :id")
        .param("id", id.value())
        .query((rs, n) -> mapApply(rs))
        .optional();
  }

  @Override
  public List<ApplyOrder> findByBatchId(String batchId) {
    return jdbc.sql("SELECT * FROM annuity_apply_order WHERE batch_id = :bid")
        .param("bid", batchId)
        .query((rs, n) -> mapApply(rs))
        .list();
  }

  @Override
  public boolean existsInTransitConflict(String bizType, String planCode) {
    Integer cnt = jdbc.sql("""
            SELECT COUNT(*) FROM annuity_apply_order
            WHERE biz_type = :bizType AND plan_code = :planCode
              AND status IN ('ACCEPTED', 'ARCHIVING')
            """)
        .param("bizType", bizType)
        .param("planCode", planCode)
        .query(Integer.class)
        .single();
    return cnt != null && cnt > 0;
  }

  @Override
  public void save(ApprovalInstance inst) {
    jdbc.sql("""
            INSERT INTO annuity_approval_instance
              (approval_id, apply_id, submitter_id, nodes_json, current_node_index, status, actions_json, created_at)
            VALUES
              (:id, :applyId, :sub, :nodes, :idx, :status, :actions, :ts)
            ON DUPLICATE KEY UPDATE
              current_node_index = VALUES(current_node_index),
              status = VALUES(status), actions_json = VALUES(actions_json)
            """)
        .param("id", inst.id().value())
        .param("applyId", inst.applyId())
        .param("sub", inst.submitterId())
        .param("nodes", toJson(inst.nodes()))
        .param("idx", inst.currentNodeIndex())
        .param("status", inst.status().name())
        .param("actions", toJson(inst.actions()))
        .param("ts", Timestamp.from(inst.createdAt()))
        .update();
  }

  @Override
  public Optional<ApprovalInstance> findByApplyId(String applyId) {
    return jdbc.sql("SELECT * FROM annuity_approval_instance WHERE apply_id = :aid")
        .param("aid", applyId)
        .query((rs, n) -> ApprovalInstance.reconstitute(
            new KernelIds.ApprovalId(rs.getString("approval_id")),
            rs.getString("apply_id"),
            rs.getString("submitter_id"),
            fromJson(rs.getString("nodes_json"), new TypeReference<>() {
            }),
            rs.getInt("current_node_index"),
            KernelEnums.ApprovalStatus.valueOf(rs.getString("status")),
            fromJson(rs.getString("actions_json"), new TypeReference<>() {
            }),
            rs.getTimestamp("created_at").toInstant()))
        .optional();
  }

  private ApplyOrder mapApply(java.sql.ResultSet rs) throws java.sql.SQLException {
    return ApplyOrder.reconstitute(
        new KernelIds.ApplyId(rs.getString("apply_id")),
        rs.getString("batch_id"),
        rs.getString("biz_type"),
        rs.getString("customer_code"),
        rs.getString("product_code"),
        rs.getString("plan_code"),
        KernelEnums.OperationMode.valueOf(rs.getString("operation_mode")),
        rs.getString("account_manager_code"),
        rs.getString("operator_id"),
        rs.getString("parsed_data_file_id"),
        rs.getString("error_report_file_id"),
        KernelEnums.ApplyStatus.valueOf(rs.getString("status")),
        fromJson(rs.getString("blockers_json"), new TypeReference<>() {
        }),
        fromJson(rs.getString("warnings_json"), new TypeReference<>() {
        }),
        rs.getBoolean("warnings_confirmed"),
        fromJson(rs.getString("materials_json"), new TypeReference<>() {
        }),
        rs.getString("acceptance_no"),
        rs.getString("receipt_file_id"),
        rs.getString("reject_reason"),
        rs.getTimestamp("created_at").toInstant());
  }

  private String toJson(Object obj) {
    try {
      return objectMapper.writeValueAsString(obj);
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  private <T> T fromJson(String json, TypeReference<T> ref) {
    try {
      return objectMapper.readValue(json, ref);
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }
}
