package com.alpha.system.web;

import com.alpha.core.auth.api.AuthContextAccessor;
import com.alpha.core.auth.api.AuthSessionContext;
import com.alpha.core.auth.api.ChannelType;
import com.alpha.core.auth.api.CheckPermission;
import com.alpha.core.config.api.DictItem;
import com.alpha.core.exception.BusinessException;
import com.alpha.core.web.api.ApiResult;
import com.alpha.core.web.api.WebError;
import com.alpha.system.api.SystemDtos;
import com.alpha.system.config.DictConfigAdminService;
import com.alpha.system.message.SiteMessageService;
import com.alpha.system.notice.NoticeService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 平台公共支撑服务控制器：统一承接字典配置管理、站内信收件箱与业务公告确认。
 */
@RestController
@RequestMapping("/api/v1/system")
public class SystemAdminController {

  private final DictConfigAdminService dictConfigService;
  private final SiteMessageService messageService;
  private final NoticeService noticeService;
  private final AuthContextAccessor authContext;

  public SystemAdminController(
      DictConfigAdminService dictConfigService,
      SiteMessageService messageService,
      NoticeService noticeService,
      AuthContextAccessor authContext) {
    this.dictConfigService = dictConfigService;
    this.messageService = messageService;
    this.noticeService = noticeService;
    this.authContext = authContext;
  }

  // ==================== 1. 字典与动态配置管理 ====================

  @GetMapping("/config/items")
  public ApiResult<List<SystemDtos.ConfigItemView>> listConfigs() {
    return ApiResult.success(dictConfigService.listConfigs());
  }

  @GetMapping("/config/items/{key}")
  public ApiResult<String> getConfig(@PathVariable String key) {
    return ApiResult.success(dictConfigService.getConfig(key));
  }

  @CheckPermission("SYS:CONFIG:WRITE")
  @PostMapping("/config/items")
  public ApiResult<Void> saveConfig(@RequestBody SystemDtos.ConfigItemReq req) {
    requireHqAdmin();
    dictConfigService.saveConfig(req);
    return ApiResult.success(null);
  }

  @GetMapping("/dicts/{dictType}")
  public ApiResult<List<DictItem>> getDict(@PathVariable String dictType) {
    return ApiResult.success(dictConfigService.getDict(dictType));
  }

  @CheckPermission("SYS:CONFIG:WRITE")
  @PostMapping("/dicts")
  public ApiResult<Void> saveDict(@RequestBody SystemDtos.DictItemReq req) {
    requireHqAdmin();
    dictConfigService.saveDict(req);
    return ApiResult.success(null);
  }

  // ==================== 2. 站内信收件箱 ====================

  @GetMapping("/messages")
  public ApiResult<SystemDtos.MessageInboxResponse> inbox() {
    AuthSessionContext ctx = authContext.requireAuthenticated();
    return ApiResult.success(messageService.inbox(ctx.loginUserId(), ctx.channel().name()));
  }

  @PostMapping("/messages/{messageId}/read")
  public ApiResult<Void> markRead(@PathVariable String messageId) {
    AuthSessionContext ctx = authContext.requireAuthenticated();
    messageService.markRead(messageId, ctx.loginUserId());
    return ApiResult.success(null);
  }

  @CheckPermission("SYS:NOTICE:PUBLISH")
  @PostMapping("/messages/send")
  public ApiResult<String> sendMessage(@RequestBody SystemDtos.SendMessageRequest req) {
    requireHqAdmin();
    return ApiResult.success(messageService.send(req));
  }

  // ==================== 3. 公告展示与确认 ====================

  @GetMapping("/notices/pending")
  public ApiResult<List<SystemDtos.NoticeView>> pendingNotices(
      @RequestParam(value = "operationMode", required = false) String operationMode,
      @RequestParam(value = "planCode", required = false) String planCode) {
    AuthSessionContext ctx = authContext.requireAuthenticated();
    String targetPlan = (planCode != null && !planCode.isBlank()) ? planCode : ctx.activePlanCode();
    return ApiResult.success(
        noticeService.pendingNotices(ctx.loginUserId(), ctx.channel().name(), operationMode, targetPlan));
  }

  @PostMapping("/notices/{noticeId}/ack")
  public ApiResult<Void> ackNotice(@PathVariable String noticeId) {
    AuthSessionContext ctx = authContext.requireAuthenticated();
    noticeService.acknowledge(noticeId, ctx.loginUserId());
    return ApiResult.success(null);
  }

  @CheckPermission("SYS:NOTICE:PUBLISH")
  @PostMapping("/notices")
  public ApiResult<String> publishNotice(@RequestBody SystemDtos.PublishNoticeRequest req) {
    requireHqAdmin();
    AuthSessionContext ctx = authContext.requireAuthenticated();
    return ApiResult.success(noticeService.publish(req, ctx.auditOperatorId()));
  }

  private void requireHqAdmin() {
    AuthSessionContext ctx = authContext.requireAuthenticated();
    if (ctx.channel() != ChannelType.HQ) {
      throw new BusinessException(WebError.FORBIDDEN).withContext("reason", "仅总部运营(HQ)渠道允许修改系统配置与发布通知");
    }
  }
}
