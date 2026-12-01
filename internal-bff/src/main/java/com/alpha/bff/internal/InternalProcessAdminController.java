package com.alpha.bff.internal;

import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.AuthSessionContext;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import com.alpha.core.web.api.ApiResult;
import com.alpha.file.api.client.FormProfileClient;
import com.alpha.kernel.application.client.AnnuityProcessClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 总部统一后台配置管理 BFF 控制器（仅限 HQ 渠道，全部通过 @HttpExchange + LoadBalancer 服务名调用）。
 */
@RestController
@RequestMapping("/api/v1/bff/internal/admin")
public class InternalProcessAdminController {

  private final AuthContextAccessor authContext;
  private final AnnuityProcessClient annuityClient;
  private final FormProfileClient formProfileClient;

  public InternalProcessAdminController(
      AuthContextAccessor authContext,
      AnnuityProcessClient annuityClient,
      FormProfileClient formProfileClient) {
    this.authContext = authContext;
    this.annuityClient = annuityClient;
    this.formProfileClient = formProfileClient;
  }

  @GetMapping("/process-profiles")
  public ApiResult<List<Map<String, Object>>> listAllProcessProfiles() {
    requireHqAdmin();
    return annuityClient.listProcessProfiles();
  }

  @PostMapping("/process-profiles")
  public ApiResult<Map<String, Object>> createProcessProfile(@RequestBody Map<String, Object> profile) {
    requireHqAdmin();
    return annuityClient.createProcessProfile(profile);
  }

  @PutMapping("/process-profiles")
  public ApiResult<Map<String, Object>> updateProcessProfile(@RequestBody Map<String, Object> profile) {
    requireHqAdmin();
    return annuityClient.updateProcessProfile(profile);
  }

  @DeleteMapping("/process-profiles/{profileKey}")
  public ApiResult<Void> deleteProcessProfile(@PathVariable String profileKey) {
    requireHqAdmin();
    return annuityClient.deleteProcessProfile(profileKey);
  }

  @PostMapping("/process-profiles/validate")
  public ApiResult<Map<String, Object>> validateProcessProfile(@RequestBody Map<String, Object> profile) {
    requireHqAdmin();
    return annuityClient.validateProcessProfile(profile);
  }

  @PostMapping("/process-profiles/preview")
  public ApiResult<Map<String, Object>> previewProcessProfile(@RequestBody Map<String, Object> previewReq) {
    requireHqAdmin();
    return annuityClient.previewProcessProfile(previewReq);
  }

  @GetMapping("/form-profiles")
  public ApiResult<List<Map<String, Object>>> listFormProfiles() {
    requireHqAdmin();
    return formProfileClient.listAll();
  }

  @PostMapping("/form-profiles")
  public ApiResult<Map<String, Object>> saveFormProfile(@RequestBody Map<String, Object> profile) {
    requireHqAdmin();
    return formProfileClient.save(profile);
  }

  private void requireHqAdmin() {
    AuthSessionContext ctx = authContext.requireAuthenticated();
    if (ctx.channel() != ChannelType.HQ) {
      throw new BusinessException(err("BFF_HQ_ONLY", "仅总部运营人员允许管理流程与表单配置"));
    }
  }

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override public String code() { return code; }
      @Override public String message() { return msg; }
    };
  }
}
