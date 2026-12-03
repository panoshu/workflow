package com.alpha.demo.config;

import com.alpha.kernel.domain.model.ApplyOrder;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.domain.port.KernelPorts;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration(proxyBeanMethods = false)
public class DemoAnnuitySpiConfiguration {

  @Bean
  @ConditionalOnMissingBean(KernelPorts.ExternalBusinessPort.class)
  public KernelPorts.ExternalBusinessPort demoExternalBusinessPort() {
    return new KernelPorts.ExternalBusinessPort() {
      @Override
      public KernelPorts.ConflictCheckResult checkConflict(String bizType, String customerCode, String planCode) {
        return new KernelPorts.ConflictCheckResult(true, null);
      }

      @Override
      public KernelPorts.ValidationOutcome validateBusiness(ApplyOrder order) {
        return new KernelPorts.ValidationOutcome(List.of(), List.of("员工存在历史待核实记录（演示提示规则）"));
      }

      @Override
      public List<String> queryRequiredMaterials(ApplyOrder order) {
        return List.of("企业年金业务申请表（盖章件）", "参保人员身份证明材料（支持ZIP压缩包）");
      }

      @Override
      public String submitToExternal(ApplyOrder order) {
        return "ACC-" + System.currentTimeMillis() % 1000000;
      }

      @Override
      public void archiveMaterials(String acceptanceNo, List<String> materialFileIds) {
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(KernelPorts.ApproverDirectoryPort.class)
  public KernelPorts.ApproverDirectoryPort demoApproverDirectoryPort() {
    return (planScope, customerCode, productCode, currentPlanCode, specificPlanCode, roleScope, targetRoleCodes, submitterId) -> {
      if (roleScope == KernelEnums.RoleScopeType.SAME_ROLE_PEER) {
        return List.of("u-op-1", "u-op-2", "u-hq-1", "u-br-1 : u-op-1");
      }
      return List.of("u-hq-1", "u-op-1", "supervisor-1");
    };
  }
}
