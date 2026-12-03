package com.alpha.bff.internet;

import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.AuthSessionContext;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.ErrorDefinition;
import com.alpha.core.web.api.ApiResult;
import com.alpha.kernel.application.client.AnnuityProcessClient;
import com.alpha.system.api.SystemDtos;
import com.alpha.system.api.SystemServiceClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 互联网渠道 BFF 控制器（通过 @HttpExchange 声明式客户端 + LoadBalancer 按服务名调用下游）。
 */
@RestController
@RequestMapping("/api/v1/bff/internet")
public class InternetBffController {

  private final AuthContextAccessor authContext;
  private final AnnuityProcessClient annuityClient;
  private final SystemServiceClient systemClient;

  public InternetBffController(
      AuthContextAccessor authContext,
      AnnuityProcessClient annuityClient,
      SystemServiceClient systemClient) {
    this.authContext = authContext;
    this.annuityClient = annuityClient;
    this.systemClient = systemClient;
  }

  private static String maskUser(String id) {
    if (id == null || id.length() <= 3) return "***";
    return id.substring(0, 2) + "***" + id.substring(id.length() - 1);
  }

  private static ErrorDefinition err(String code, String msg) {
    return new ErrorDefinition() {
      @Override
      public String code() {
        return code;
      }

      @Override
      public String message() {
        return msg;
      }
    };
  }

  @GetMapping("/workspace/summary")
  public ApiResult<Map<String, Object>> workspaceSummary() {
    AuthSessionContext ctx = authContext.requireAuthenticated();
    if (ctx.channel() != ChannelType.INTERNET) {
      throw new BusinessException(err("BFF_CHANNEL_MISMATCH", "仅互联网渠道允许访问 Internet BFF"));
    }
    Map<String, Object> summary = new LinkedHashMap<>();
    summary.put("bffName", "internet-bff");
    summary.put("portalTitle", "企业经办人自助营业厅");
    summary.put("operatorMasked", maskUser(ctx.loginUserId()));
    summary.put("activePlanCode", ctx.activePlanCode());
    summary.put("delegatedPlans", ctx.delegatedPlanCodes());
    summary.put("securityMode", "EXTERNAL_ISOLATED_MUTEX");

    try {
      ApiResult<SystemDtos.MessageInboxResponse> msgResp = systemClient.inbox();
      if (msgResp != null && msgResp.isSuccess() && msgResp.data() != null) {
        summary.put("unreadMessageCount", msgResp.data().unreadCount());
        summary.put("messages", msgResp.data().items());
      }
      ApiResult<List<SystemDtos.NoticeView>> noticeResp = systemClient.pendingNotices(null, ctx.activePlanCode());
      if (noticeResp != null && noticeResp.isSuccess()) {
        summary.put("pendingNotices", noticeResp.data());
      }
    } catch (Exception ignored) {
      summary.put("unreadMessageCount", 0);
      summary.put("messages", List.of());
      summary.put("pendingNotices", List.of());
    }
    return ApiResult.success(summary);
  }

  @GetMapping("/applies/{applyId}/view")
  public ApiResult<Map<String, Object>> getApplyView(@PathVariable String applyId) {
    AuthSessionContext ctx = authContext.requireAuthenticated();
    if (ctx.channel() != ChannelType.INTERNET) {
      throw new BusinessException(err("BFF_CHANNEL_MISMATCH", "仅互联网渠道允许访问 Internet BFF"));
    }
    ApiResult<Map<String, Object>> snapResp = annuityClient.getApplySnapshot(applyId);
    ApiResult<List<Map<String, Object>>> timelineResp = annuityClient.getApplyTimeline(applyId);

    Map<String, Object> snap = snapResp != null && snapResp.isSuccess() ? snapResp.data() : Map.of();
    if (snap != null && snap.get("planCode") != null) {
      authContext.checkPlanScope(String.valueOf(snap.get("planCode")));
    }
    Map<String, Object> view = new LinkedHashMap<>();
    view.put("apply", snap);
    view.put("timeline", timelineResp != null && timelineResp.isSuccess() ? timelineResp.data() : List.of());
    view.put("channelView", "INTERNET_SELF_SERVICE");
    return ApiResult.success(view);
  }
}
