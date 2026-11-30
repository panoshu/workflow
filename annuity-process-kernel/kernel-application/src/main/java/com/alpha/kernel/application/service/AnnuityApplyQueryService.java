package com.alpha.kernel.application.service;

import com.alpha.core.exception.BusinessException;
import com.alpha.kernel.application.profile.ProcessProfile;
import com.alpha.kernel.domain.exception.KernelError;
import com.alpha.kernel.domain.model.ApplyOrder;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.KernelIds;
import com.alpha.kernel.domain.port.KernelPorts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 申请单只读查询服务（CQRS 读模型投影）。
 */
@Service
@Transactional(readOnly = true)
public class AnnuityApplyQueryService {

  private final KernelPorts.ApplyOrderRepository applyRepository;
  private final KernelPorts.ApprovalInstanceRepository approvalRepository;
  private final KernelPorts.ExternalBusinessPort externalPort;
  private final ProcessProfile.Repository profileRepository;

  public AnnuityApplyQueryService(
      KernelPorts.ApplyOrderRepository applyRepository,
      KernelPorts.ApprovalInstanceRepository approvalRepository,
      KernelPorts.ExternalBusinessPort externalPort,
      ProcessProfile.Repository profileRepository) {
    this.applyRepository = applyRepository;
    this.approvalRepository = approvalRepository;
    this.externalPort = externalPort;
    this.profileRepository = profileRepository;
  }

  public ProcessSnapshot getProcessSnapshot(String applyId) {
    ApplyOrder order =
        applyRepository
            .findById(new KernelIds.ApplyId(applyId))
            .orElseThrow(() -> new BusinessException(KernelError.APPLY_NOT_FOUND));
    ProcessProfile profile = resolveProfile(order);
    return projectSnapshot(order, profile);
  }

  ProcessSnapshot projectSnapshot(ApplyOrder order, ProcessProfile profile) {
    List<String> requiredMaterials =
        (order.status() == KernelEnums.ApplyStatus.MATERIALS_PENDING
            || order.status() == KernelEnums.ApplyStatus.READY_TO_SUBMIT)
            ? externalPort.queryRequiredMaterials(order)
            : List.of();

    List<String> approvers = List.of();
    if (order.status() == KernelEnums.ApplyStatus.PENDING_APPROVAL) {
      approvers =
          approvalRepository
              .findByApplyId(order.id().value())
              .map(a -> a.nodes().get(a.currentNodeIndex()).eligibleApprovers())
              .orElse(List.of());
    }

    return new ProcessSnapshot(
        order.id().value(),
        order.batchId(),
        order.bizType(),
        order.planCode(),
        order.status(),
        order.nextHumanAction(),
        order.parsedDataFileId(),
        order.errorReportFileId(),
        order.blockerMessages(),
        order.warningMessages(),
        order.warningsConfirmed(),
        requiredMaterials,
        order.materialFileIds(),
        approvers,
        order.acceptanceNo(),
        order.receiptFileId(),
        profile.uiSchema());
  }

  ProcessProfile resolveProfile(ApplyOrder order) {
    return profileRepository.resolve(
        order.bizType(),
        order.customerCode(),
        order.productCode(),
        order.planCode(),
        order.operationMode(),
        order.accountManagerCode());
  }
}
