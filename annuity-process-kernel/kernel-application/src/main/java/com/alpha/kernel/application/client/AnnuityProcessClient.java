package com.alpha.kernel.application.client;

import com.alpha.core.web.api.ApiResult;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.DeleteExchange;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.annotation.PutExchange;

import java.util.List;
import java.util.Map;

/**
 * 年金业务流程与配置管理 @HttpExchange 声明式客户端接口。
 */
@HttpExchange("/api/v1/annuity")
public interface AnnuityProcessClient {

  @GetExchange("/applies/{applyId}")
  ApiResult<Map<String, Object>> getApplySnapshot(@PathVariable("applyId") String applyId);

  @GetExchange("/applies/{applyId}/timeline")
  ApiResult<List<Map<String, Object>>> getApplyTimeline(@PathVariable("applyId") String applyId);

  @GetExchange("/process-profiles")
  ApiResult<List<Map<String, Object>>> listProcessProfiles();

  @PostExchange("/process-profiles")
  ApiResult<Map<String, Object>> createProcessProfile(@RequestBody Map<String, Object> profile);

  @PutExchange("/process-profiles")
  ApiResult<Map<String, Object>> updateProcessProfile(@RequestBody Map<String, Object> profile);

  @DeleteExchange("/process-profiles/{profileKey}")
  ApiResult<Void> deleteProcessProfile(@PathVariable("profileKey") String profileKey);

  @PostExchange("/process-profiles/validate")
  ApiResult<Map<String, Object>> validateProcessProfile(@RequestBody Map<String, Object> profile);

  @PostExchange("/process-profiles/preview")
  ApiResult<Map<String, Object>> previewProcessProfile(@RequestBody Map<String, Object> previewReq);
}
