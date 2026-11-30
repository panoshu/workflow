package com.alpha.core.auth.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 防水平越权注解：校验目标计划编号必须等于当前会话锁定的 activePlanCode（或在有效代办范围内）。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface CheckPlanScope {
  /** SpEL 表达式提取目标 planCode，例如 "#planCode" 或 "#req.planCode()" */
  String value();
}
