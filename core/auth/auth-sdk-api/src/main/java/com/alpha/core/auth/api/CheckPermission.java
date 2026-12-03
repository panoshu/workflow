package com.alpha.core.auth.api;

import java.lang.annotation.*;

/**
 * 声明式细粒度功能权限校验注解（支持方法级与类级拦截）。
 *
 * <p>权限码遵循 {@code <BIZ_DOMAIN>:<ACTION>} 规范，例如：
 * <ul>
 *   <li>{@code ANNUITY_ENROLL:VIEW}：参保数据详情查询</li>
 *   <li>{@code ANNUITY_ENROLL:APPLY}：参保经办办理/上传/提交</li>
 *   <li>{@code ANNUITY_ENROLL:APPROVE}：参保管理审核/驳回</li>
 * </ul>
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface CheckPermission {

  /**
   * 所需权限码列表
   */
  String[] value();

  /**
   * 校验模式：ALL 表示全部满足（默认）；ANY 表示满足任一即可
   */
  Mode mode() default Mode.ALL;

  enum Mode {
    ALL,
    ANY
  }
}
