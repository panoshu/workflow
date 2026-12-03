package com.alpha.core.captcha;

import java.lang.annotation.*;

/**
 * 声明式人机校验注解：
 * <p>标注在任意控制器或服务方法上，即可在进入业务逻辑前强制校验一次性 {@code X-Captcha-Pass-Token} 凭证，
 * 并受 {@code alpha.captcha.scenes.<SCENE>.enabled} 配置动态控制开关。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireHumanVerify {

  /**
   * 业务场景编码（如 SMS_SEND、FILE_DOWNLOAD、FILE_UPLOAD）
   */
  String scene();
}
