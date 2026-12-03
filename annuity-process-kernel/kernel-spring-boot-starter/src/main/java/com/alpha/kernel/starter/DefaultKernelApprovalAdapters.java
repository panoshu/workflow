package com.alpha.kernel.starter;

import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.port.KernelPorts;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import java.util.List;
import java.util.Optional;

/**
 * 审批演进相关 SPI 默认兜底装配：
 * <p>当宿主服务未连接 external-service 或尚未提供自定义用户权限查询实现时提供兜底，
 * 确保流程内核及独立单元测试开箱即用；宿主服务声明真实 Bean 后自动让位。
 */
@AutoConfiguration
public class DefaultKernelApprovalAdapters {

  @Bean
  @ConditionalOnMissingBean(KernelPorts.OrgHierarchyPort.class)
  public KernelPorts.OrgHierarchyPort fallbackOrgHierarchyPort() {
    return new KernelPorts.OrgHierarchyPort() {
      @Override
      public Optional<OrgNode> findOrgNode(String orgId) {
        if ("ORG-HQ".equals(orgId)) {
          return Optional.of(new OrgNode("ORG-HQ", "总部受托中心", null, 1, List.of(), true));
        }
        return Optional.of(new OrgNode(orgId, orgId, "ORG-HQ", 2, List.of(), false));
      }

      @Override
      public List<OrgNode> listDirectSiblings(String orgId) {
        return List.of();
      }

      @Override
      public List<OrgNode> listAncestors(String orgId) {
        if ("ORG-HQ".equals(orgId)) {
          return List.of();
        }
        return List.of(new OrgNode("ORG-HQ", "总部受托中心", null, 1, List.of(), true));
      }

      @Override
      public Optional<OrgNode> findHqOrg() {
        return Optional.of(new OrgNode("ORG-HQ", "总部受托中心", null, 1, List.of(), true));
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(KernelPorts.ApprovalUserQueryPort.class)
  public KernelPorts.ApprovalUserQueryPort fallbackApprovalUserQueryPort(
      ObjectProvider<KernelPorts.ApproverDirectoryPort> legacyDirectoryProvider) {
    KernelPorts.ApproverDirectoryPort legacy = legacyDirectoryProvider.getIfAvailable();
    return new KernelPorts.ApprovalUserQueryPort() {
      @Override
      public boolean isUserEligible(ApprovalEligibilityQuery query, String userId) {
        return listCurrentEligibleUserIds(query).contains(userId);
      }

      @Override
      public List<String> listCurrentEligibleUserIds(ApprovalEligibilityQuery query) {
        if (legacy != null) {
          String orgId =
              query.targetOrgIds() != null && !query.targetOrgIds().isEmpty()
                  ? query.targetOrgIds().getFirst()
                  : null;
          String planCode =
              query.targetPlanCodes() != null && !query.targetPlanCodes().isEmpty()
                  ? query.targetPlanCodes().getFirst()
                  : null;
          String submitter =
              query.excludedUserIds() != null && !query.excludedUserIds().isEmpty()
                  ? query.excludedUserIds().getFirst()
                  : null;
          KernelEnums.PlanScopeType ps =
              "HQ".equalsIgnoreCase(query.channel())
                  ? KernelEnums.PlanScopeType.ALL_PLANS_OF_CUSTOMER
                  : KernelEnums.PlanScopeType.CURRENT_PLAN;
          KernelEnums.RoleScopeType rs =
              submitter != null
                  ? KernelEnums.RoleScopeType.SAME_ROLE_PEER
                  : KernelEnums.RoleScopeType.SPECIFIED_ROLE;
          List<String> legacyUsers =
              legacy.resolveApprovers(
                  ps, orgId, null, planCode, planCode, rs, query.roleCodes(), submitter);
          if (query.excludedUserIds() != null && !query.excludedUserIds().isEmpty()) {
            return legacyUsers.stream()
                .filter(u -> !query.excludedUserIds().contains(u))
                .toList();
          }
          return legacyUsers;
        }
        return List.of("u-hq-1", "u-op-2");
      }
    };
  }
}
