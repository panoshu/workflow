package com.alpha.core.exception;

/**
 * 业务异常
 * <p>
 * 用于预期的业务逻辑阻断（如：用户不存在、库存不足）。
 * 全局处理器按 WARN 处理；仅当携带 cause（说明背后有非预期原因）时才输出堆栈。
 * <p>
 * 如果某些业务异常被高频用作流程控制，可仿照 {@link DomainException} 使用
 * {@code super(error, cause, false)} 关闭堆栈采集。
 *
 * @author <a href="mailto: hup@cj-pension.com.cn">hupan</a>
 * @version 1.1
 * @since 2026/5/19 14:53
 */
public class BusinessException extends BaseException {

  public BusinessException(ErrorDefinition error) {
    super(error);
  }

  public BusinessException(ErrorDefinition error, Throwable cause) {
    super(error, cause);
  }

  @Override
  public BusinessException withUserDetail(String detail) {
    super.withUserDetail(detail);
    return this;
  }

  @Override
  public BusinessException withLogDetail(String detail) {
    super.withLogDetail(detail);
    return this;
  }

  @Override
  public BusinessException withContext(String key, Object value) {
    super.withContext(key, value);
    return this;
  }
}
