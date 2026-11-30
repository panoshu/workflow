package com.alpha.kernel.domain.port;

import com.alpha.kernel.domain.model.ApplyOrder;
import com.alpha.kernel.domain.model.ApprovalInstance;
import com.alpha.kernel.domain.model.BusinessBatch;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.KernelIds;
import java.util.List;
import java.util.Optional;

public final class KernelPorts {
  private KernelPorts() {}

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
  }

  public interface ExternalBusinessPort {
    ConflictCheckResult checkConflict(String bizType, String customerCode, String planCode);

    ValidationOutcome validateBusiness(ApplyOrder order);

    List<String> queryRequiredMaterials(ApplyOrder order);

    String submitToExternal(ApplyOrder order);

    void archiveMaterials(String acceptanceNo, List<String> materialFileIds);
  }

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

  public record ConflictCheckResult(boolean allowed, String reason) {}

  public record ValidationOutcome(List<String> blockers, List<String> warnings) {}
}
