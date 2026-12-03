package com.alpha.auth.adapter.web;

import com.alpha.core.captcha.HumanChallengeService;
import com.alpha.core.web.api.ApiResult;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 统一公开人机校验控制器（免登录访问，供前端在发短信、下载/上传文件等高风险操作前获取挑战并换取一次性 passToken）。
 */
@RestController
@RequestMapping("/public/v1/captcha")
public class CaptchaController {

  private final HumanChallengeService challengeService;

  public CaptchaController(HumanChallengeService challengeService) {
    this.challengeService = challengeService;
  }

  @PostMapping("/challenge")
  public ApiResult<HumanChallengeService.ChallengeCreated> createChallenge(
      @RequestBody ChallengeRequest req, HttpServletRequest httpRequest) {
    return ApiResult.success(
        challengeService.createChallenge(
            req.scene(), req.preferredType(), httpRequest.getRemoteAddr()));
  }

  @PostMapping("/verify")
  public ApiResult<HumanChallengeService.VerifyResult> verifyChallenge(
      @RequestBody VerifyRequest req, HttpServletRequest httpRequest) {
    return ApiResult.success(
        challengeService.verifyChallenge(
            req.challengeId(),
            req.captchaType(),
            req.payload() != null ? req.payload() : Map.of(),
            httpRequest.getRemoteAddr()));
  }

  public record ChallengeRequest(String scene, String preferredType) {
  }

  public record VerifyRequest(
      String challengeId, String captchaType, Map<String, Object> payload) {
  }
}
