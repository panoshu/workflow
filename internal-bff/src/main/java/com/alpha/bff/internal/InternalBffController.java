package com.alpha.bff.internal;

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
 * 内部与网点共用 BFF 控制器（通过 @HttpExchange 声明式客户端 + LoadBalancer 按服务名调用下游）。
 */
@RestController
@RequestMapping("/api/v1/bff/internal")
public class InternalBffController {

  private final AuthContextAccessor authContext;
  private final AnnuityProcessClient annuityClient;
  private final SystemServiceClient systemClient;

  public InternalBffController(
      AuthContextAccessor authContext,
      AnnuityProcessClient annuityClient,
      SystemServiceClient systemClient) {
    this.authContext = authContext;
    this.annuityClient = annuityClient;
    this.systemClient = systemClient;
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
    if (ctx.channel() == ChannelType.INTERNET) {
      throw new BusinessException(err("BFF_CHANNEL_FORBIDDEN", "互联网渠道无权访问内部 BFF"));
    }
    Map<String, Object> summary = new LinkedHashMap<>();
    summary.put("bffName", "internal-bff");
    summary.put("channel", ctx.channel().name());
    summary.put("activePlanCode", ctx.activePlanCode());
    if (ctx.channel() == ChannelType.HQ) {
      summary.put("portalTitle", "总部内部业务运营中心");
      summary.put("mode", "HQ_OPERATION");
      summary.put("crossPlanEnabled", true);
      summary.put("canOnboardCustomer", authContext.hasPermission("SYS:CUSTOMER:OPEN"));
    } else {
      summary.put("portalTitle", "合作银行网点专线柜面");
      summary.put("mode", "BRANCH_COUNTER");
      summary.put("secondaryAuthLocked", ctx.activePlanCode() != null);
      summary.put("dualAuditOperator", ctx.tellerId() + ":" + ctx.operatorId());
    }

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
    if (ctx.channel() == ChannelType.INTERNET) {
      throw new BusinessException(err("BFF_CHANNEL_FORBIDDEN", "互联网渠道无权访问内部 BFF"));
    }
    ApiResult<Map<String, Object>> snapResp = annuityClient.getApplySnapshot(applyId);
    ApiResult<List<Map<String, Object>>> timelineResp = annuityClient.getApplyTimeline(applyId);

    Map<String, Object> view = new LinkedHashMap<>();
    view.put("apply", snapResp != null && snapResp.isSuccess() ? snapResp.data() : Map.of());
    view.put("timeline", timelineResp != null && timelineResp.isSuccess() ? timelineResp.data() : List.of());
    view.put("channelView", ctx.channel() == ChannelType.HQ ? "HQ_OPERATION" : "BRANCH_COUNTER");
    view.put("dualAuditId", ctx.channel() == ChannelType.BRANCH ? ctx.tellerId() + ":" + ctx.operatorId() : ctx.loginUserId());
    return ApiResult.success(view);
  }
}
