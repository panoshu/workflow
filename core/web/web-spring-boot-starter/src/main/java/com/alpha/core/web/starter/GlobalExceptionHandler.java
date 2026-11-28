package com.alpha.core.web.starter;

import com.alpha.core.exception.*;
import com.alpha.core.web.api.ApiResult;
import com.alpha.core.web.api.WebError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolationException;
import lombok.NonNull;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.lang.Nullable;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.util.DisconnectedClientHelper;
import org.springframework.web.util.WebUtils;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 全局异常处理器
 * <p>
 * 设计要点：
 * <ol>
 *   <li>继承 {@link ResponseEntityExceptionHandler}：Spring MVC 自身抛出的标准异常
 *       （400/404/405/406/415/413/503 等）全部由父类路由，这里只统一把响应体改写为 {@link ApiResult}，
 *       不再需要逐个手写，也不会漏掉。</li>
 *   <li>业务 / 领域异常：HTTP 200 + 业务码（沿用原有约定）。</li>
 *   <li>系统异常 / 兜底：HTTP 500，error 日志带堆栈，响应不泄露内部信息。</li>
 *   <li>认证 / 授权异常：HTTP 401 / 403，便于网关、前端拦截器、监控按状态码判断。</li>
 *   <li>校验明细统一：同时兼容 Spring/Jakarta 注解校验与纯 Java {@link ValueValidationException} 自校验，
 *       统一提取为 {@link FieldViolation} 写入 {@link ApiResult#details()}。</li>
 *   <li>日志分级：预期内异常（业务、校验、404）warn 且不打堆栈；仅真正的系统错误打堆栈。</li>
 * </ol>
 * 多个 {@code @RestControllerAdvice} 并存时，可按需在类上加 {@code @Order}。
 *
 * @author <a href="mailto: panoshu@gmail.com">panoshu</a>
 * @since 2025/12/16 21:19
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  private static final String VALIDATION_FALLBACK_MESSAGE = "参数校验失败";

  // ======================================================================
  // 一、业务层异常（HTTP 200 + 业务码）
  // ======================================================================

  @ExceptionHandler({DomainException.class, BusinessException.class})
  public ApiResult<Void> handleBizException(BaseException e, HttpServletRequest request) {
    var event = log.atWarn()
        .setMessage("业务异常 | URI: [{}] | {}")
        .addArgument(request.getRequestURI())
        .addArgument(e.logMessage())
        .addKeyValue("errorCode", e.code());
    e.getLogContext().forEach(event::addKeyValue); // 结构化日志（JSON layout / ELK）可按字段检索
    if (e.getCause() != null) {
      event.setCause(e); // 带 cause 说明背后有非预期原因，保留堆栈
    }
    event.log();
    return ApiResult.failure(e.errorDefinition(), e.displayMessage());
  }

  // ======================================================================
  // 二、系统异常（HTTP 500）
  // ======================================================================

  @ExceptionHandler(SystemException.class)
  @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
  public ApiResult<Void> handleSystemException(SystemException e, HttpServletRequest request) {
    log.error("系统异常 | URI: [{}] | {}", request.getRequestURI(), e.logMessage(), e);
    return ApiResult.failure(e.errorDefinition(), e.displayMessage());
  }

  // ======================================================================
  // 三、参数校验（补齐父类未路由的校验异常，统一汇入 handleExceptionInternal）
  // ======================================================================

  @ExceptionHandler({BindException.class, ConstraintViolationException.class, ValueValidationException.class})
  public ResponseEntity<Object> handleValidationException(Exception e, WebRequest request) {
    return handleExceptionInternal(e, null, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);
  }

  // ======================================================================
  // 四、Spring MVC 标准异常 + 校验异常的统一出口
  // ======================================================================

  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      @NonNull Exception ex, @Nullable Object body, @NonNull HttpHeaders headers,
      @NonNull HttpStatusCode status, @NonNull WebRequest request) {

    ErrorDefinition error = errorFor(ex, status);
    List<FieldViolation> violations = extractViolations(ex, status);
    String message = !violations.isEmpty()
        ? formatValidationSummary(violations)
        : messageFor(status, error);

    if (status.is5xxServerError()) {
      log.error("请求处理异常 [{}] | URI: [{}]", status.value(), uriOf(request), ex);
    } else {
      // 4xx 是客户端问题（含爬虫探测 404）：warn、不打堆栈；堆栈放 debug
      log.warn("请求异常 [{}] | URI: [{}] | {} | {}", status.value(), uriOf(request),
          ex.getClass().getSimpleName(), !violations.isEmpty() ? message : ex.getMessage());
      log.debug("请求异常详情", ex);
    }

    // 与父类行为保持一致：500 时把异常暴露给容器的错误页机制
    if (status.value() == HttpStatus.INTERNAL_SERVER_ERROR.value()) {
      request.setAttribute(WebUtils.ERROR_EXCEPTION_ATTRIBUTE, ex, WebRequest.SCOPE_REQUEST);
    }
    return respond(status, headers, error, message, violations);
  }

  // ======================================================================
  // 五、兜底
  // ======================================================================

  @ExceptionHandler(Exception.class)
  public ResponseEntity<Object> handleUnknownException(
      Exception e, HttpServletRequest request, HttpServletResponse response) {

    // [防线1] 客户端已断开：没人接收响应，不是服务端错误，debug 即可
    if (DisconnectedClientHelper.isClientDisconnectedException(e)) {
      log.debug("Client disconnected: {} {}", request.getMethod(), request.getRequestURI());
      return null;
    }

    // [防线2] 响应已提交：无法再写 JSON，只记录
    if (response.isCommitted()) {
      log.warn("Response already committed, skip writing error body | URI: [{}]", request.getRequestURI(), e);
      return null;
    }

    // [防线3] 真正的未知异常
    log.error("Unexpected error | URI: [{}]", request.getRequestURI(), e);
    return respond(HttpStatus.INTERNAL_SERVER_ERROR, null, WebError.UNKNOWN_ERROR, null, List.of());
  }

  // ======================================================================
  // 内部工具方法
  // ======================================================================

  /**
   * 唯一的响应出口：显式 JSON（避免 406 场景再次写出失败）、保留父类给的响应头（如 405 的 Allow）、
   * 自动填充字段级校验明细 {@code details}。message 为 null 时使用错误定义的标准话术。
   */
  private ResponseEntity<Object> respond(
      HttpStatusCode status, @Nullable HttpHeaders headers, ErrorDefinition error,
      @Nullable String message, List<FieldViolation> details) {

    HttpHeaders responseHeaders = new HttpHeaders();
    if (headers != null) {
      responseHeaders.putAll(headers);
    }
    responseHeaders.setContentType(MediaType.APPLICATION_JSON);

    ApiResult<Void> body = ApiResult.failure(error, message, details, null);
    return new ResponseEntity<>(body, responseHeaders, status);
  }

  /**
   * 提取 4xx 客户端校验异常的字段级明细，非校验异常或 5xx 服务端异常返回空列表。
   */
  private List<FieldViolation> extractViolations(Exception ex, HttpStatusCode status) {
    if (!status.is4xxClientError()) {
      return List.of();
    }

    return switch (ex) {
      case HttpMessageNotReadableException e -> fromMessageNotReadable(e);
      case ValueValidationException e -> e.getViolations();
      case BindException e -> fromBindException(e); // 涵盖 MethodArgumentNotValidException
      case HandlerMethodValidationException e -> fromHandlerMethodValidation(e);
      case ConstraintViolationException e -> fromConstraintViolation(e);
      case null, default -> List.of();
    };
  }

  /**
   * 解包 JSON 反序列化阶段触发的纯 Java 值对象自校验异常（兼容 Jackson 2/3 及其他 JSON 库）。
   */
  private List<FieldViolation> fromMessageNotReadable(HttpMessageNotReadableException ex) {
    String parentPath = extractParentPath(ex);

    if (findCause(ex, ValueValidationException.class) instanceof ValueValidationException vve) {
      return parentPath.isEmpty()
          ? vve.getViolations()
          : vve.getViolations().stream()
          .map(v -> new FieldViolation(parentPath + "." + v.field(), v.code(), v.message()))
          .toList();
    }

    // 兜底：兼容未封装为 ValueValidationException 的普通 IllegalArgumentException
    if (findCause(ex, IllegalArgumentException.class) instanceof IllegalArgumentException iae
        && !(iae instanceof NumberFormatException)) {
      return List.of(new FieldViolation(
          parentPath.isEmpty() ? "request" : parentPath,
          "INVALID_ARGUMENT",
          Objects.requireNonNullElse(iae.getMessage(), VALIDATION_FALLBACK_MESSAGE)
      ));
    }

    return List.of();
  }

  private List<FieldViolation> fromBindException(BindException ex) {
    return ex.getBindingResult().getFieldErrors().stream()
        .map(fe -> new FieldViolation(
            fe.getField(),
            Objects.requireNonNullElse(fe.getCode(), "INVALID_PARAMETER"),
            Objects.requireNonNullElse(fe.getDefaultMessage(), VALIDATION_FALLBACK_MESSAGE)
        ))
        .toList();
  }

  private List<FieldViolation> fromHandlerMethodValidation(HandlerMethodValidationException ex) {
    return ex.getAllErrors().stream()
        .map(this::toFieldViolation)
        .filter(Objects::nonNull)
        .toList();
  }

  private List<FieldViolation> fromConstraintViolation(ConstraintViolationException ex) {
    return ex.getConstraintViolations().stream()
        .map(v -> {
          String path = v.getPropertyPath().toString();
          String field = path.substring(path.lastIndexOf('.') + 1);
          String code = v.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName();
          return new FieldViolation(field, code, v.getMessage());
        })
        .toList();
  }

  @Nullable
  private FieldViolation toFieldViolation(MessageSourceResolvable error) {
    String text = error.getDefaultMessage();
    if (text == null) {
      return null;
    }
    if (error instanceof FieldError springFe) {
      return new FieldViolation(
          springFe.getField(),
          Objects.requireNonNullElse(springFe.getCode(), "INVALID_PARAMETER"),
          text
      );
    }
    return new FieldViolation("parameter", "INVALID_PARAMETER", text);
  }

  /**
   * 合并全部校验明细为摘要话术（去重，避免用户"改一个、再报一个"）。
   * 若产品只想提示一条，把 joining 换成 findFirst 即可。
   */
  private String formatValidationSummary(List<FieldViolation> violations) {
    String joined = violations.stream()
        .map(v -> v.field() + " " + v.message())
        .distinct()
        .collect(Collectors.joining("; "));
    return joined.isEmpty() ? VALIDATION_FALLBACK_MESSAGE : joined;
  }

  /**
   * 沿异常链查找指定类型的根因异常（零第三方依赖）。
   */
  @Nullable
  private <T extends Throwable> T findCause(Throwable throwable, Class<T> targetType) {
    Throwable current = throwable;
    while (current != null) {
      if (targetType.isInstance(current)) {
        return targetType.cast(current);
      }
      current = current.getCause();
    }
    return null;
  }

  /**
   * 反射提取嵌套反序列化路径（如 "pageQuery"），避免 web-api 模块直接强依赖 jackson-databind；
   * 兼容 Jackson 2 (com.fasterxml.jackson) 与 Jackson 3 (tools.jackson)，其他 JSON 库自动降级为空串。
   */
  private String extractParentPath(Throwable ex) {
    Throwable current = ex;
    while (current != null) {
      try {
        Method getPath = current.getClass().getMethod("getPath");
        if (getPath.invoke(current) instanceof List<?> pathList && !pathList.isEmpty()) {
          return pathList.stream()
              .map(this::resolvePathSegment)
              .filter(Objects::nonNull)
              .collect(Collectors.joining("."));
        }
      } catch (ReflectiveOperationException ignored) {
        // 非包含 getPath() 的异常节点，继续向上查找 cause
      }
      current = current.getCause();
    }
    return "";
  }

  @Nullable
  private String resolvePathSegment(Object ref) {
    try {
      Object fieldName = ref.getClass().getMethod("getFieldName").invoke(ref);
      if (fieldName != null) {
        return fieldName.toString();
      }
      Object index = ref.getClass().getMethod("getIndex").invoke(ref);
      if (index instanceof Integer idx && idx >= 0) {
        return "[" + idx + "]";
      }
    } catch (ReflectiveOperationException ignored) {
      // 忽略不支持的引用结构
    }
    return null;
  }

  /**
   * 异常 / HTTP 状态码 -> 错误定义。需要更细的错误码时，在 WebError 中新增常量再补分支。
   */
  private ErrorDefinition errorFor(Exception ex, HttpStatusCode status) {
    if (ex instanceof AsyncRequestTimeoutException) {
      return WebError.TIMEOUT_ERROR;
    }
    return switch (status.value()) {
      case 400 -> WebError.BAD_REQUEST;
      case 401 -> WebError.UNAUTHORIZED;
      case 403 -> WebError.FORBIDDEN;
      case 404 -> WebError.NOT_FOUND;
      case 405 -> WebError.METHOD_NOT_ALLOWED;
      case 408, 504 -> WebError.TIMEOUT_ERROR;
      case 429 -> WebError.TOO_MANY_REQUESTS;
      case 503 -> WebError.SERVICE_DEGRADATION;
      default -> status.is5xxServerError() ? WebError.INTERNAL_SERVER_ERROR : WebError.BAD_REQUEST;
    };
  }

  /**
   * 对外话术：默认取错误定义的标准话术，个别状态码细化。
   * 建议后续把 406 / 413 / 415 也沉淀为 WebError 常量，这里就可以删掉。
   */
  private String messageFor(HttpStatusCode status, ErrorDefinition error) {
    return switch (status.value()) {
      case 406 -> "不支持的响应格式";
      case 413 -> "上传内容过大";
      case 415 -> "不支持的请求内容类型";
      default -> error.message();
    };
  }

  private String uriOf(WebRequest request) {
    return request instanceof ServletWebRequest swr ? swr.getRequest().getRequestURI() : "unknown";
  }
}
