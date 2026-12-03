package com.alpha.system.web;

import com.alpha.core.captcha.RequireHumanVerify;
import com.alpha.core.web.api.ApiResult;
import com.alpha.system.api.SystemDtos;
import com.alpha.system.api.VerificationCodeClient;
import com.alpha.system.notify.verify.VerificationCodeService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 统一验证码发送与核销接口控制器。
 */
@RestController
@RequestMapping("/api/v1/system/verify-codes")
public class VerificationCodeController implements VerificationCodeClient {

  private final VerificationCodeService codeService;
  private final HttpServletRequest httpRequest;

  public VerificationCodeController(VerificationCodeService codeService, HttpServletRequest httpRequest) {
    this.codeService = codeService;
    this.httpRequest = httpRequest;
  }

  @Override
  @RequireHumanVerify(scene = "SMS_SEND")
  public ApiResult<SystemDtos.SendVerifyCodeResponse> send(@RequestBody SystemDtos.SendVerifyCodeRequest request) {
    String ip = (request.clientIp() != null && !request.clientIp().isBlank())
        ? request.clientIp()
        : httpRequest.getRemoteAddr();
    return ApiResult.success(codeService.sendCode(new SystemDtos.SendVerifyCodeRequest(
        request.scene(), request.channel(), request.target(), ip, request.userId())));
  }

  @Override
  public ApiResult<SystemDtos.VerifyCodeCheckResponse> verify(@RequestBody SystemDtos.VerifyCodeCheckRequest request) {
    return ApiResult.success(codeService.verifyCode(request));
  }
}
