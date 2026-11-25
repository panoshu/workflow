package com.alpha.core.exception;

/**
 * 领域异常
 * <p>
 * 用于 Domain 层（Entity, Aggregate, DomainService）中的业务规则校验失败。
 * <ol>
 *   <li>视为业务逻辑的一部分，全局处理器按 WARN 处理，响应与 {@link BusinessException} 一致。</li>
 *   <li>默认不采集堆栈（流程控制型异常，开销极小）。如果带有 cause，cause 自身的堆栈仍会保留。</li>
 * </ol>
 *
 * @author <a href="mailto: hup@cj-pension.com.cn">hupan</a>
 * @version 1.1
 * @since 2026/5/19 14:53
 */
public class DomainException extends BaseException {

  public DomainException(ErrorDefinition error) {
    super(error, null, false);
  }

  public DomainException(ErrorDefinition error, Throwable cause) {
    super(error, cause, false);
  }

  @Override
  public DomainException withUserDetail(String detail) {
    super.withUserDetail(detail);
    return this;
  }

  @Override
  public DomainException withLogDetail(String detail) {
    super.withLogDetail(detail);
    return this;
  }

  @Override
  public DomainException withContext(String key, Object value) {
    super.withContext(key, value);
    return this;
  }
}
