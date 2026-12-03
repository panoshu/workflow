package com.alpha.kernel.infrastructure.repository;

import com.alpha.kernel.domain.model.*;
import com.alpha.kernel.domain.port.KernelPorts;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Repository
public class JdbcKernelRepositories
    implements KernelPorts.BusinessBatchRepository,
    KernelPorts.ApplyOrderRepository,
    KernelPorts.ApprovalInstanceRepository {

  private final JdbcClient jdbc;
  private final ObjectMapper objectMapper;

  public JdbcKernelRepositories(JdbcClient jdbc, ObjectMapper objectMapper) {
    this.jdbc = jdbc;
    this.objectMapper = objectMapper.copy().registerModule(new JavaTimeModule());
  }

  @Override
  public void save(BusinessBatch b) {
    jdbc.sql(
            """
                INSERT INTO annuity_business_batch
                  (batch_id, biz_type, customer_code, product_code, plan_code, operation_mode,
                   account_manager_code, operator_id, status, apply_ids_json, completed_apply_ids_json,
                   failed_apply_ids_json, cancel_reason, created_at)
                VALUES
                  (:id, :bizType, :customerCode, :productCode, :planCode, :mode,
                   :am, :op, :status, :applyIds, :completedIds, :failedIds, :cancelReason, :ts)
                ON DUPLICATE KEY UPDATE
                  status = VALUES(status),
                  apply_ids_json = VALUES(apply_ids_json),
                  completed_apply_ids_json = VALUES(completed_apply_ids_json),
                  failed_apply_ids_json = VALUES(failed_apply_ids_json),
                  cancel_reason = VALUES(cancel_reason)
                """)
        .param("id", b.id().value())
        .param("bizType", b.bizType())
        .param("customerCode", b.customerCode())
        .param("productCode", b.productCode())
        .param("planCode", b.planCode())
        .param("mode", b.operationMode().name())
        .param("am", b.accountManagerCode())
        .param("op", b.operatorId())
        .param("status", b.status().name())
        .param("applyIds", toJson(b.applyIds()))
        .param("completedIds", toJson(b.completedApplyIds()))
        .param("failedIds", toJson(b.failedApplyIds()))
        .param("cancelReason", b.cancelReason())
        .param("ts", Timestamp.from(b.createdAt()))
        .update();
  }

  @Override
  public Optional<BusinessBatch> findById(KernelIds.BatchId id) {
    return jdbc.sql("SELECT * FROM annuity_business_batch WHERE batch_id = :id")
        .param("id", id.value())
        .query(
            (rs, n) ->
                BusinessBatch.reconstitute(
                    new KernelIds.BatchId(rs.getString("batch_id")),
                    rs.getString("biz_type"),
                    rs.getString("customer_code"),
                    rs.getString("product_code"),
                    rs.getString("plan_code"),
                    KernelEnums.OperationMode.valueOf(rs.getString("operation_mode")),
                    rs.getString("account_manager_code"),
                    rs.getString("operator_id"),
                    KernelEnums.BatchStatus.valueOf(rs.getString("status")),
                    fromJson(rs.getString("apply_ids_json"), new TypeReference<List<String>>() {
                    }),
                    fromJson(
                        rs.getString("completed_apply_ids_json"), new TypeReference<Set<String>>() {
                        }),
                    fromJson(
                        rs.getString("failed_apply_ids_json"), new TypeReference<Set<String>>() {
                        }),
                    rs.getString("cancel_reason"),
                    rs.getTimestamp("created_at").toInstant()))
        .optional();
  }

  @Override
  public void save(ApplyOrder o) {
    jdbc.sql(
            """
                INSERT INTO annuity_apply_order
                  (apply_id, batch_id, biz_type, customer_code, product_code, plan_code, operation_mode,
                   account_manager_code, operator_id, configured_steps_json, current_step_index,
                   status, pending_action_json, waiting_event_type, acceptance_no, attributes_json,
                   trails_json, reject_reason, created_at)
                VALUES
                  (:id, :batchId, :bizType, :customerCode, :productCode, :planCode, :mode,
                   :am, :op, :steps, :stepIdx, :status, :pendingAction, :waitEvent, :accNo, :attrs,
                   :trails, :rej, :ts)
                ON DUPLICATE KEY UPDATE
                  current_step_index = VALUES(current_step_index),
                  status = VALUES(status),
                  pending_action_json = VALUES(pending_action_json),
                  waiting_event_type = VALUES(waiting_event_type),
                  acceptance_no = VALUES(acceptance_no),
                  attributes_json = VALUES(attributes_json),
                  trails_json = VALUES(trails_json),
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
        .param("steps", toJson(o.configuredSteps()))
        .param("stepIdx", o.currentStepIndex())
        .param("status", o.status().name())
        .param("pendingAction", o.pendingAction() == null ? null : toJson(o.pendingAction()))
        .param("waitEvent", o.waitingEventType())
        .param("accNo", o.acceptanceNo())
        .param("attrs", toJson(o.attributes()))
        .param("trails", toJson(o.trails()))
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
    Integer cnt =
        jdbc.sql(
                """
                    SELECT COUNT(*) FROM annuity_apply_order
                    WHERE biz_type = :bizType AND plan_code = :planCode
                      AND status IN ('RUNNING', 'WAITING_HUMAN', 'WAITING_ASYNC')
                    """)
            .param("bizType", bizType)
            .param("planCode", planCode)
            .query(Integer.class)
            .single();
    return cnt > 0;
  }

  @Override
  public void save(ApprovalInstance inst) {
    jdbc.sql(
            """
                INSERT INTO annuity_approval_instance
                  (approval_id, apply_id, submitter_id, nodes_json, current_node_index, status, actions_json, created_at)
                VALUES
                  (:id, :applyId, :sub, :nodes, :idx, :status, :actions, :ts)
                ON DUPLICATE KEY UPDATE
                  nodes_json = VALUES(nodes_json),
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
  public Optional<ApprovalInstance> findPendingByApplyId(String applyId) {
    return jdbc.sql(
            "SELECT * FROM annuity_approval_instance WHERE apply_id = :aid AND status = 'PENDING'")
        .param("aid", applyId)
        .query((rs, n) -> mapApproval(rs))
        .optional();
  }

  @Override
  public List<ApprovalInstance> findAllByApplyId(String applyId) {
    return jdbc.sql(
            "SELECT * FROM annuity_approval_instance WHERE apply_id = :aid ORDER BY created_at ASC")
        .param("aid", applyId)
        .query((rs, n) -> mapApproval(rs))
        .list();
  }

  @Override
  public List<ApprovalInstance> findPendingAll() {
    return jdbc.sql(
            "SELECT * FROM annuity_approval_instance WHERE status = 'PENDING' ORDER BY created_at ASC")
        .query((rs, n) -> mapApproval(rs))
        .list();
  }

  private ApprovalInstance mapApproval(ResultSet rs) throws SQLException {
    return ApprovalInstance.reconstitute(
        new KernelIds.ApprovalId(rs.getString("approval_id")),
        rs.getString("apply_id"),
        rs.getString("submitter_id"),
        fromJson(rs.getString("nodes_json"), new TypeReference<>() {
        }),
        rs.getInt("current_node_index"),
        KernelEnums.ApprovalStatus.valueOf(rs.getString("status")),
        fromJson(rs.getString("actions_json"), new TypeReference<>() {
        }),
        rs.getTimestamp("created_at").toInstant());
  }

  private ApplyOrder mapApply(ResultSet rs) throws SQLException {
    String pendingJson = rs.getString("pending_action_json");
    StepExecutionModels.HumanActionSpec pendingAction =
        (pendingJson == null || pendingJson.isBlank())
            ? null
            : fromJson(pendingJson, new TypeReference<>() {
        });

    List<String> steps = fromJson(rs.getString("configured_steps_json"), new TypeReference<>() {
    });
    Map<String, Object> attrs = fromJson(rs.getString("attributes_json"), new TypeReference<>() {
    });
    List<StepExecutionModels.StepTrail> trails =
        fromJson(rs.getString("trails_json"), new TypeReference<>() {
        });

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
        steps,
        rs.getInt("current_step_index"),
        StepExecutionModels.OrderLifecycleStatus.valueOf(rs.getString("status")),
        pendingAction,
        rs.getString("waiting_event_type"),
        rs.getString("acceptance_no"),
        attrs,
        trails,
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
