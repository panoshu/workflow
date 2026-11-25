package com.alpha.core.exception;

/**
 * 错误定义：异常的静态身份（错误码）与标准用户话术。
 * <p>
 * 通常由各模块的枚举实现（如 CommonError）。约定：
 * <ol>
 *   <li>错误码全局唯一，建议用单元测试扫描所有实现类校验不重复；</li>
 *   <li>message 是可直接展示给用户的话术，不得包含内部细节。</li>
 * </ol>
 *
 * @author <a href="mailto: hup@cj-pension.com.cn">hupan</a>
 * @version 1.1
 * @since 2026/5/19 14:53
 */
public interface ErrorDefinition {

  String code();

  String message();

  default String errorInfo() {
    return "[" + code() + "] " + message();
  }
}
