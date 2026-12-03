package com.alpha.core.captcha;

import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 声明式人机校验切面：拦截 {@link RequireHumanVerify} 方法，提取请求头 {@code X-Captcha-Pass-Token} 并原子消费。
 */
@Aspect
public class HumanVerifyAspect {

  public static final String HEADER_PASS_TOKEN = "X-Captcha-Pass-Token";

  private final HumanChallengeService challengeService;

  public HumanVerifyAspect(HumanChallengeService challengeService) {
    this.challengeService = challengeService;
  }

  @Around("@annotation(requireHumanVerify)")
  public Object around(ProceedingJoinPoint pjp, RequireHumanVerify requireHumanVerify)
      throws Throwable {
    String passToken = null;
    String clientIp = null;
    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
      HttpServletRequest request = attrs.getRequest();
      passToken = request.getHeader(HEADER_PASS_TOKEN);
      clientIp = request.getRemoteAddr();
    }
    challengeService.assertAndConsumePassToken(requireHumanVerify.scene(), passToken, clientIp);
    return pjp.proceed();
  }
}
