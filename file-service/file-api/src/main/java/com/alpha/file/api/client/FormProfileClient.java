package com.alpha.file.api.client;

import com.alpha.core.web.api.ApiResult;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.util.List;
import java.util.Map;

/**
 * 表单解析配置管理 @HttpExchange 声明式客户端接口。
 */
@HttpExchange("/api/v1/files/parse-profiles")
public interface FormProfileClient {

  @GetExchange
  ApiResult<List<Map<String, Object>>> listAll();

  @PostExchange
  ApiResult<Map<String, Object>> save(@RequestBody Map<String, Object> profile);
}
