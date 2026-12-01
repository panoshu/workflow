package com.alpha.system.api;

import com.alpha.core.web.api.ApiResult;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.util.List;

/**
 * 平台公共支撑服务 @HttpExchange 声明式客户端接口。
 */
@HttpExchange("/api/v1/system")
public interface SystemServiceClient {

  @GetExchange("/messages")
  ApiResult<SystemDtos.MessageInboxResponse> inbox();

  @GetExchange("/notices/pending")
  ApiResult<List<SystemDtos.NoticeView>> pendingNotices(
      @RequestParam(value = "operationMode", required = false) String operationMode,
      @RequestParam(value = "planCode", required = false) String planCode);
}
