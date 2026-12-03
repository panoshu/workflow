package com.alpha.kernel.application.approval;

import com.alpha.kernel.domain.model.ApprovalInstance;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.model.ProcessRule;

import java.util.List;

/**
 * 审批节点定位扩展点（SPI）：
 * <p>将“审批规则配置（如本机构互审、同级平行机构、上级逐级、指定层级、指定机构、总部）”
 * 解耦为独立的可插拔解析器，未来新增任何审批范围类型只需新增实现 Bean，无需改动审批引擎核心逻辑。
 */
public interface ApprovalNodeResolver {

  boolean supports(KernelEnums.TargetScopeType scopeType);

  /**
   * 将单条 {@link ProcessRule.ApprovalNodeSpec} 解析为 1 个或多个有序 {@link ApprovalInstance.NodeSnapshot}。
   * （例如 {@code ANCESTOR_UPWARD} 会按组织树自下而上展开为多个顺序审批节点。）
   */
  List<ApprovalInstance.NodeSnapshot> resolve(ResolveRequest request);

  record ResolveRequest(
      ProcessRule.ApprovalNodeSpec spec,
      String customerCode,
      String productCode,
      String planCode,
      String submitterId) {
  }
}
