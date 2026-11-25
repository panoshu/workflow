package com.alpha.core.exception;

import java.io.Serial;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 基础异常类（抽象）。
 * <p>
 * 设计要点：
 * <ol>
 *   <li>身份与动态分离：ErrorDefinition 只提供静态身份和标准话术，动态信息通过 withXxx 传入。</li>
 *   <li>面向用户与面向运维分离：userDetail 仅供前端展示补充说明，logContext / logDetail 专供日志与 ELK。</li>
 *   <li>getMessage() 返回完整日志信息：任何框架或工具（含堆栈打印、Sentry 等）拿到的都是带上下文的信息，
 *       <b>严禁</b>将 getMessage() 直接返回给前端，对外只能用 {@link #displayMessage()}。</li>
 *   <li>异常对象是可变的、线程封闭的：只应在 {@code throw new ...} 处就地构造，不要缓存为 static 常量复用。</li>
 *   <li>logContext 的值会被原样写入日志：禁止放入身份证号、手机号、密码、Token 等敏感信息。</li>
 *   <li>抽象强制：业务方只能实例化其子类（{@link DomainException}、{@link BusinessException}、
 *       {@link SystemException}）。</li>
 * </ol>
 *
 * @author <a href="mailto: hup@cj-pension.com.cn">hupan</a>
 * @version 1.1
 * @since 2026/5/19 14:52
 */
public abstract class BaseException extends RuntimeException {

  @Serial
  private static final long serialVersionUID = 1L;

  /**
   * 错误码定义，异常的静态身份和标准用户提示
   */
  private final ErrorDefinition errorDefinition;
  /**
   * 面向运维的结构化上下文，LinkedHashMap 保证插入顺序
   */
  private final Map<String, Object> logContext = new LinkedHashMap<>();
  /**
   * 面向用户的动态补充说明，如："当前库存为5"
   */
  private String userDetail;
  /**
   * 面向日志的动态补充说明，如："cache key 失效"
   */
  private String logDetail;

  protected BaseException(ErrorDefinition errorDefinition) {
    this(errorDefinition, null, true);
  }

  protected BaseException(ErrorDefinition errorDefinition, Throwable cause) {
    this(errorDefinition, cause, true);
  }

  /**
   * @param writableStackTrace false 时不采集堆栈（同时关闭 suppression），用于流程控制型异常，开销接近普通对象
   */
  protected BaseException(ErrorDefinition errorDefinition, Throwable cause, boolean writableStackTrace) {
    super(requireDefinition(errorDefinition).errorInfo(), cause, writableStackTrace, writableStackTrace);
    this.errorDefinition = errorDefinition;
  }

  private static ErrorDefinition requireDefinition(ErrorDefinition definition) {
    return Objects.requireNonNull(definition, "errorDefinition must not be null");
  }

  public BaseException withUserDetail(String detail) {
    this.userDetail = detail;
    return this;
  }

  public BaseException withLogDetail(String detail) {
    this.logDetail = detail;
    return this;
  }

  public BaseException withContext(String key, Object value) {
    Objects.requireNonNull(key, "context key must not be null");
    this.logContext.put(key, value);
    return this;
  }

  /**
   * 面向前端的完整提示：标准话术 + 可选的用户补充说明。
   * 子类可覆盖（例如 {@link SystemException} 会忽略补充说明以防泄露内部信息）。
   */
  public String displayMessage() {
    if (userDetail == null || userDetail.isBlank()) {
      return errorDefinition.message();
    }
    return errorDefinition.message() + "，" + userDetail;
  }

  /**
   * 面向运维的完整信息：ErrorInfo + LogDetail + LogContext。
   */
  public String logMessage() {
    StringBuilder builder = new StringBuilder(errorDefinition.errorInfo());
    if (logDetail != null && !logDetail.isBlank()) {
      builder.append(" | LogDetail: [").append(logDetail).append("]");
    }
    if (!logContext.isEmpty()) {
      builder.append(" | Context: ").append(logContext);
    }
    return builder.toString();
  }

  /**
   * 动态信息是后续 withXxx 追加的，构造时的 message 会过期，因此这里实时计算。
   */
  @Override
  public String getMessage() {
    return logMessage();
  }

  /**
   * 上下文快照（保持插入顺序，且与异常内部状态隔离）。
   */
  public Map<String, Object> getLogContext() {
    return Collections.unmodifiableMap(new LinkedHashMap<>(logContext));
  }

  public ErrorDefinition errorDefinition() {
    return errorDefinition;
  }

  public String code() {
    return errorDefinition.code();
  }
}
