package com.alpha.system.api;

import com.alpha.core.web.api.ApiResult;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/**
 * 统一验证码生成、发送与核销 @HttpExchange 声明式客户端接口。
 */
@HttpExchange("/api/v1/system/verify-codes")
public interface VerificationCodeClient {

  @PostExchange("/send")
  ApiResult<SystemDtos.SendVerifyCodeResponse> send(@RequestBody SystemDtos.SendVerifyCodeRequest request);

  @PostExchange("/verify")
  ApiResult<SystemDtos.VerifyCodeCheckResponse> verify(@RequestBody SystemDtos.VerifyCodeCheckRequest request);
}
