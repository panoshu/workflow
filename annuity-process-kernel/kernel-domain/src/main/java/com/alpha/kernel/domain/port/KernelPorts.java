package com.alpha.kernel.domain.port;

import com.alpha.kernel.domain.model.*;

import java.util.List;
import java.util.Optional;

public final class KernelPorts {
  private KernelPorts() {
  }

  public interface BusinessBatchRepository {
    void save(BusinessBatch batch);

    Optional<BusinessBatch> findById(KernelIds.BatchId id);
  }

  public interface ApplyOrderRepository {
    void save(ApplyOrder order);

    Optional<ApplyOrder> findById(KernelIds.ApplyId id);

    List<ApplyOrder> findByBatchId(String batchId);

    boolean existsInTransitConflict(String bizType, String planCode);
  }

  public interface ApprovalInstanceRepository {
    void save(ApprovalInstance instance);

    Optional<ApprovalInstance> findPendingByApplyId(String applyId);

    default List<ApprovalInstance> findAllByApplyId(String applyId) {
      return findPendingByApplyId(applyId).map(List::of).orElse(List.of());
    }

    default List<ApprovalInstance> findPendingAll() {
      return List.of();
    }
  }

  public interface ExternalBusinessPort {
    ConflictCheckResult checkConflict(String bizType, String customerCode, String planCode);

    ValidationOutcome validateBusiness(ApplyOrder order);

    List<String> queryRequiredMaterials(ApplyOrder order);

    String submitToExternal(ApplyOrder order);

    void archiveMaterials(String acceptanceNo, List<String> materialFileIds);
  }

  /**
   * 外部客户/机构层级查询防腐端口（内核领域层仅依赖此稳定接口，底层由 infrastructure 委托 external-service）。
   */
  public interface OrgHierarchyPort {
    Optional<OrgNode> findOrgNode(String orgId);

    List<OrgNode> listDirectSiblings(String orgId);

    /**
     * 返回上级祖先机构列表，顺序为从近到远（直接父机构 -> 祖父机构 -> ... -> 根机构）
     */
    List<OrgNode> listAncestors(String orgId);

    Optional<OrgNode> findHqOrg();

    record OrgNode(
        String orgId,
        String orgName,
        String parentOrgId,
        int level,
        List<String> boundPlanCodes,
        boolean hq) {
    }
  }

  /**
   * 实时审批资格校验与候选人查询端口（解决“人员入离职/调岗导致在途任务找不到人或新人看不到”的问题）。
   * <p>ApprovalInstance 仅固化机构与角色资格条件，每次鉴权或待办查询均通过本端口动态计算当前有资格人员。
   */
  public interface ApprovalUserQueryPort {
    boolean isUserEligible(ApprovalEligibilityQuery query, String userId);

    List<String> listCurrentEligibleUserIds(ApprovalEligibilityQuery query);

    record ApprovalEligibilityQuery(
        List<String> targetOrgIds,
        List<String> targetPlanCodes,
        String channel,
        List<String> roleCodes,
        List<String> excludedUserIds) {
    }
  }

  /**
   * 兼容保留旧版静态审批人解析端口。
   */
  public interface ApproverDirectoryPort {
    List<String> resolveApprovers(
        KernelEnums.PlanScopeType planScope,
        String customerCode,
        String productCode,
        String currentPlanCode,
        String specificPlanCode,
        KernelEnums.RoleScopeType roleScope,
        List<String> targetRoleCodes,
        String submitterId);
  }

  /**
   * 受理回执单据生成端口（防腐层：屏蔽底层 file-service 模板渲染协议）。
   */
  public interface ReceiptDocumentPort {
    String generateAcceptanceReceipt(
        ApplyOrder order, String acceptanceNo, String templateCode, String operatorId);
  }

  public record ConflictCheckResult(boolean allowed, String reason) {
  }

  public record ValidationOutcome(List<String> blockers, List<String> warnings) {
  }
}
