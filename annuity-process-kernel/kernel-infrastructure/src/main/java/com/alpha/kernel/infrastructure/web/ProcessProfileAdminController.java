package com.alpha.kernel.infrastructure.web;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import com.alpha.core.web.api.ApiResult;
import com.alpha.kernel.application.profile.ProcessProfile;
import com.alpha.kernel.domain.spi.ProcessStepHandler;
import com.alpha.kernel.domain.model.KernelEnums;
import com.alpha.kernel.infrastructure.profile.JdbcProcessProfileRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 业务流程与审批配置管理控制器（按服务归属范围提供 CRUD、SPI 合法性校验与 6 维预览演练）。
 */
@RestController
@RequestMapping("${alpha.kernel.web.base-path:/api/v1/annuity}/process-profiles")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "alpha.kernel.web", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ProcessProfileAdminController {

  private final JdbcProcessProfileRepository profileRepository;
  private final Set<String> registeredStepCodes;

  public ProcessProfileAdminController(
      JdbcProcessProfileRepository profileRepository,
      List<ProcessStepHandler> stepHandlers) {
    this.profileRepository = profileRepository;
    this.registeredStepCodes = stepHandlers.stream()
        .map(ProcessStepHandler::stepCode)
        .collect(Collectors.toSet());
  }

  @GetMapping
  public ApiResult<List<ProcessProfile>> listAll() {
    return ApiResult.success(profileRepository.findAllOwned());
  }

  @GetMapping("/{profileKey}")
  public ApiResult<ProcessProfile> getByKey(@PathVariable String profileKey) {
    return ApiResult.success(profileRepository.findByKey(profileKey)
        .orElseThrow(() -> new BusinessException(err("PROFILE_NOT_FOUND", "流程配置不存在: " + profileKey))));
  }

  @PostMapping
  public ApiResult<ProcessProfile> create(@RequestBody ProcessProfile profile) {
    return ApiResult.success(profileRepository.save(profile));
  }

  @PutMapping
  public ApiResult<ProcessProfile> update(@RequestBody ProcessProfile profile) {
    return ApiResult.success(profileRepository.save(profile));
  }

  @DeleteMapping("/{profileKey}")
  public ApiResult<Void> delete(@PathVariable String profileKey) {
    profileRepository.deleteByKey(profileKey);
    return ApiResult.success(null);
  }

  /**
   * 校验流程与审批配置的合法性（检查步骤编码是否均已在当前服务注册 ProcessStepHandler，避免配错导致流程卡死）。
   */
  @PostMapping("/validate")
  public ApiResult<ValidationResult> validate(@RequestBody ProcessProfile profile) {
    List<String> errors = new ArrayList<>();
    if (profile.bizType() == null || profile.bizType().isBlank()) {
      errors.add("bizType 不能为空");
    }
    if (profile.steps() == null || profile.steps().isEmpty()) {
      errors.add("steps 步骤列表不能为空");
    } else {
      for (String step : profile.steps()) {
        if (!registeredStepCodes.contains(step)) {
          errors.add("未注册的步骤处理器 stepCode=" + step + "（当前服务已注册: " + registeredStepCodes + "）");
        }
      }
    }
    if (profile.approval() != null && profile.approval().enabled()) {
      if (profile.approval().nodes() == null || profile.approval().nodes().isEmpty()) {
        errors.add("开启审批时至少需配置 1 个审批节点");
      } else {
        for (ProcessProfile.ApprovalNodeRule n : profile.approval().nodes()) {
          if (n.planScope() == KernelEnums.PlanScopeType.SPECIFIC_PLAN
              && (n.specificPlanCode() == null || n.specificPlanCode().isBlank())) {
            errors.add("节点 " + n.nodeOrder() + " 选择 SPECIFIC_PLAN 时必须指定 specificPlanCode");
          }
        }
      }
    }
    return ApiResult.success(new ValidationResult(errors.isEmpty(), errors, registeredStepCodes));
  }

  /**
   * 6 维要素模拟预览：输入业务要素，返回命中的流程与审批配置及展开链路。
   */
  @PostMapping("/preview")
  public ApiResult<PreviewResult> preview(@RequestBody PreviewRequest req) {
    ProcessProfile matched = profileRepository.previewMatch(
        req.bizType(), req.customerCode(), req.productCode(),
        req.planCode(), req.operationMode(), req.accountManagerCode())
        .orElseThrow(() -> new BusinessException(err("PROFILE_NO_MATCH", "未匹配到适用的流程配置")));
    int score = profileRepository.computeScore(matched);
    return ApiResult.success(new PreviewResult(
        matched.profileKey(), score, matched.steps(), matched.approval(), matched.receiptTemplateCode()));
  }

  public record ValidationResult(boolean valid, List<String> errors, Set<String> registeredSteps) {}

  public record PreviewRequest(
      String bizType,
      String customerCode,
      String productCode,
      String planCode,
      KernelEnums.OperationMode operationMode,
      String accountManagerCode
  ) {}

  public record PreviewResult(
      String matchedProfileKey,
      int specificityScore,
      List<String> steps,
      ProcessProfile.ApprovalConfig approval,
      String receiptTemplateCode
  ) {}

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override public String code() { return code; }
      @Override public String message() { return msg; }
    };
  }
}
