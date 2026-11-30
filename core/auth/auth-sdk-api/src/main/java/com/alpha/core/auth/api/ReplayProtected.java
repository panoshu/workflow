package com.alpha.core.auth.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 防交易重放注解：校验请求头 X-Nonce + X-Timestamp，同一 Nonce 在窗口期内仅允许消费一次。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface ReplayProtected {
  long windowSeconds() default 300;
}
